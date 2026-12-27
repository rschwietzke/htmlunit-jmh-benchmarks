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
import java.util.concurrent.TimeUnit;

import org.htmlunit.cyberneko.HTMLConfiguration;
import org.htmlunit.cyberneko.HTMLElements;
import org.htmlunit.cyberneko.html.dom.HTMLDocumentImpl;
import org.htmlunit.cyberneko.parsers.DOMParser;
import org.htmlunit.cyberneko.parsers.SAXParser;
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
 * Stress-tests structural and adversarial ~100 KB HTML document shapes:
 * attribute-heavy (fast-path quoted vs entity/unquoted fallback), high-cardinality
 * custom names (&gt;1000 distinct element/attribute names exceeding internal caches),
 * malformed tag balancing, active formatting stack adoption agency, inline SVG &amp; XML
 * namespaces, script/style/comment/CDATA bulk scanning, entity-dense text, and
 * all-uppercase legacy HTML.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 4, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 2, timeUnit = TimeUnit.SECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms1g", "-Xmx1g", "-XX:+AlwaysPreTouch"})
public class NekoDocumentShapeBenchmark {

    private static final HTMLElements HTML_ELEMENTS = new HTMLElements();

    @Param({
        "attr-clean-quoted",
        "attr-entities-unquoted",
        "high-cardinality-names",
        "malformed-tag-balancing",
        "formatting-adoption-agency",
        "svg-and-namespaces",
        "script-style-comments-cdata",
        "entity-dense-text",
        "uppercase-legacy"
    })
    String shape;

    private byte[] htmlBytes;
    private SinkXniHandler xniHandler;
    private SinkSaxHandler saxHandler;
    private HTMLConfiguration reusedXni;
    private SAXParser reusedSax;
    private DOMParser reusedDom;

    @Setup(Level.Trial)
    public void setup() throws Exception {
        htmlBytes = NekoBenchmarkSupport.buildDocumentShapePayload(shape);

        xniHandler = new SinkXniHandler();
        saxHandler = new SinkSaxHandler();

        reusedXni = new HTMLConfiguration(HTML_ELEMENTS);
        reusedXni.setDocumentHandler(xniHandler);

        reusedSax = new SAXParser(HTML_ELEMENTS);
        reusedSax.setContentHandler(saxHandler);
        reusedSax.setProperty("http://xml.org/sax/properties/lexical-handler", saxHandler);

        reusedDom = new DOMParser(HTML_ELEMENTS, HTMLDocumentImpl.class);
    }

    @Benchmark
    public int xniReused() throws Exception {
        xniHandler.resetSink();
        reusedXni.parse(new XMLInputSource(null, shape, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return xniHandler.sink();
    }

    @Benchmark
    public int saxReused() throws Exception {
        saxHandler.resetSink();
        reusedSax.parse(new XMLInputSource(null, shape, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return saxHandler.sink();
    }

    @Benchmark
    public Document domReused() throws Exception {
        reusedDom.parse(new XMLInputSource(null, shape, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return reusedDom.getDocument();
    }

    @Benchmark
    public Document domFreshWithCache() throws Exception {
        final DOMParser parser =
                new DOMParser(new HTMLElements.HTMLElementsWithCache(HTML_ELEMENTS), HTMLDocumentImpl.class);
        parser.parse(new XMLInputSource(null, shape, null, new ByteArrayInputStream(htmlBytes), "UTF-8"));
        return parser.getDocument();
    }
}
