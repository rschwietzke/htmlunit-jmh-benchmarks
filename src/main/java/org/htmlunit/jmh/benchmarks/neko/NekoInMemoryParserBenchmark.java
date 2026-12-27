/*
 * Copyright (c) 2002-2026 Gargoyle Software Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.htmlunit.jmh.benchmarks.neko;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.util.concurrent.TimeUnit;

import org.htmlunit.cyberneko.HTMLConfiguration;
import org.htmlunit.cyberneko.HTMLElements;
import org.htmlunit.cyberneko.HTMLScanner;
import org.htmlunit.cyberneko.html.dom.HTMLDocumentImpl;
import org.htmlunit.cyberneko.parsers.DOMParser;
import org.htmlunit.cyberneko.parsers.SAXParser;
import org.htmlunit.cyberneko.xerces.dom.DocumentImpl;
import org.htmlunit.cyberneko.xerces.xni.parser.XMLInputSource;
import org.htmlunit.jmh.benchmarks.neko.NekoBenchmarkSupport.SinkSaxHandler;
import org.htmlunit.jmh.benchmarks.neko.NekoBenchmarkSupport.SinkXniHandler;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.w3c.dom.Document;

/**
 * Pure in-memory JMH benchmark across the 5 real-world HTML files, eliminating filesystem
 * {@code FileInputStream} and URL resolution noise while separating fresh-parser construction
 * from reused-parser steady-state throughput and byte-decoding vs {@link StringReader}.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 4, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 2, timeUnit = TimeUnit.SECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms2g", "-Xmx2g", "-XX:+AlwaysPreTouch"})
public class NekoInMemoryParserBenchmark {

    private static final String FEATURE_AUGMENTATIONS = "http://cyberneko.org/html/features/augmentations";
    private static final String FEATURE_REPORT_ERRORS = "http://cyberneko.org/html/features/report-errors";
    private static final String FEATURE_PARSE_NOSCRIPT = "http://cyberneko.org/html/features/parse-noscript-content";

    private static final HTMLElements HTML_ELEMENTS = new HTMLElements();

    @Param({
        "simple.html",
        "small-xc-homepage.html",
        "wikipedia-de-hp.html",
        "puma-de-hp.html",
        "html-standard.html"
    })
    String fileName;

    private byte[] htmlBytes;
    private String htmlString;

    private SinkXniHandler xniHandler;
    private SinkSaxHandler saxHandler;

    private HTMLConfiguration reusedXni;
    private SAXParser reusedSax;
    private DOMParser reusedDomHtml;
    private DOMParser reusedDomCore;

    @Setup(Level.Trial)
    public void setup() throws Exception {
        htmlBytes = NekoBenchmarkSupport.loadResourceBytes(fileName);
        htmlString = NekoBenchmarkSupport.loadResourceUtf8(fileName);

        xniHandler = new SinkXniHandler();
        saxHandler = new SinkSaxHandler();

        reusedXni = new HTMLConfiguration(HTML_ELEMENTS);
        reusedXni.setDocumentHandler(xniHandler);

        reusedSax = new SAXParser(HTML_ELEMENTS);
        reusedSax.setContentHandler(saxHandler);
        reusedSax.setProperty("http://xml.org/sax/properties/lexical-handler", saxHandler);

        reusedDomHtml = new DOMParser(HTML_ELEMENTS, HTMLDocumentImpl.class);
        reusedDomCore = new DOMParser(HTML_ELEMENTS, DocumentImpl.class);
    }

    @Benchmark
    public int xniFreshBytes() throws Exception {
        xniHandler.resetSink();
        final HTMLConfiguration parser = new HTMLConfiguration(HTML_ELEMENTS);
        parser.setDocumentHandler(xniHandler);
        parser.parse(new XMLInputSource(null, fileName, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return xniHandler.sink();
    }

    /**
     * Exact XNI configuration used by HtmlUnit's {@code HtmlUnitNekoDOMBuilder} when parsing
     * an HTTP response with an authoritative UTF-8 {@code Content-Type} header.
     */
    @Benchmark
    public int xniFreshHtmlUnitConfig() throws Exception {
        xniHandler.resetSink();
        final HTMLConfiguration parser =
                new HTMLConfiguration(new HTMLElements.HTMLElementsWithCache(HTML_ELEMENTS));
        parser.setFeature(FEATURE_AUGMENTATIONS, true);
        parser.setFeature(FEATURE_REPORT_ERRORS, false);
        parser.setFeature(FEATURE_PARSE_NOSCRIPT, false);
        parser.setFeature(HTMLScanner.ALLOW_SELFCLOSING_IFRAME, false);
        parser.setFeature(HTMLScanner.IGNORE_SPECIFIED_CHARSET, true);
        parser.setDocumentHandler(xniHandler);
        parser.parse(new XMLInputSource(null, fileName, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return xniHandler.sink();
    }

    @Benchmark
    public int xniReusedBytes() throws Exception {
        xniHandler.resetSink();
        reusedXni.parse(new XMLInputSource(null, fileName, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return xniHandler.sink();
    }

    @Benchmark
    public int xniReusedStringReader() throws Exception {
        xniHandler.resetSink();
        reusedXni.parse(new XMLInputSource(null, fileName, null, new StringReader(htmlString), "UTF-8"));
        return xniHandler.sink();
    }

    @Benchmark
    public int saxFreshBytes() throws Exception {
        saxHandler.resetSink();
        final SAXParser parser = new SAXParser(HTML_ELEMENTS);
        parser.setContentHandler(saxHandler);
        parser.setProperty("http://xml.org/sax/properties/lexical-handler", saxHandler);
        parser.parse(new XMLInputSource(null, fileName, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return saxHandler.sink();
    }

    @Benchmark
    public int saxReusedBytes() throws Exception {
        saxHandler.resetSink();
        reusedSax.parse(new XMLInputSource(null, fileName, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return saxHandler.sink();
    }

    @Benchmark
    public Document domFreshHtmlDoc() throws Exception {
        final DOMParser parser = new DOMParser(HTML_ELEMENTS, HTMLDocumentImpl.class);
        parser.parse(new XMLInputSource(null, fileName, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return parser.getDocument();
    }

    @Benchmark
    public Document domReusedHtmlDoc() throws Exception {
        reusedDomHtml.parse(new XMLInputSource(null, fileName, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return reusedDomHtml.getDocument();
    }

    @Benchmark
    public Document domReusedCoreDoc() throws Exception {
        reusedDomCore.parse(new XMLInputSource(null, fileName, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return reusedDomCore.getDocument();
    }
}
