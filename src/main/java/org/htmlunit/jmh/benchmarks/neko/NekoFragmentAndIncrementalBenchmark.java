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

import java.io.StringReader;
import java.util.concurrent.TimeUnit;

import org.htmlunit.cyberneko.HTMLConfiguration;
import org.htmlunit.cyberneko.HTMLElements;
import org.htmlunit.cyberneko.HTMLScanner;
import org.htmlunit.cyberneko.HTMLTagBalancer;
import org.htmlunit.cyberneko.html.dom.HTMLDocumentImpl;
import org.htmlunit.cyberneko.parsers.DOMFragmentParser;
import org.htmlunit.cyberneko.xerces.xni.QName;
import org.htmlunit.cyberneko.xerces.xni.parser.XMLInputSource;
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
import org.w3c.dom.DocumentFragment;
import org.xml.sax.InputSource;

/**
 * Benchmarks HTML fragment parsing ({@link DOMFragmentParser} fresh vs reused,
 * XNI {@code FRAGMENT_CONTEXT_STACK} {@code innerHTML} parsing, and incremental
 * {@code document.write()} evaluation via {@code startScriptCreatedParser}).
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 4, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 2, timeUnit = TimeUnit.SECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms1g", "-Xmx1g", "-XX:+AlwaysPreTouch"})
public class NekoFragmentAndIncrementalBenchmark {

    private static final HTMLElements HTML_ELEMENTS = new HTMLElements();
    private static final QName[] BODY_DIV_CONTEXT = {
        new QName(null, "html", "html", null),
        new QName(null, "body", "body", null),
        new QName(null, "div", "div", null)
    };

    @Param({
        "tiny-120b",
        "component-2.5kb",
        "chunked-text-32kb"
    })
    String fragmentType;

    private String fragmentHtml;
    private String[] incrementalChunks;
    private HTMLDocumentImpl ownerDocument;
    private DOMFragmentParser reusedFragmentParser;
    private SinkXniHandler xniHandler;

    @Setup(Level.Trial)
    public void setup() {
        ownerDocument = new HTMLDocumentImpl();
        reusedFragmentParser = new DOMFragmentParser(HTML_ELEMENTS);
        xniHandler = new SinkXniHandler();

        switch (fragmentType) {
            case "tiny-120b":
                fragmentHtml = "<span class=\"badge badge-primary\" data-count=\"42\">"
                        + "<strong>42</strong> items &amp; notifications</span>";
                break;
            case "component-2.5kb": {
                final StringBuilder sb = new StringBuilder(2600);
                for (int i = 0; i < 8; i++) {
                    sb.append("<article class=\"product-tile\" data-sku=\"SKU-").append(1000 + i)
                      .append("\" data-available=\"true\"><header><h4 class=\"title\">Running Shoe Pro ")
                      .append(i).append("</h4><span class=\"price\">129,95 &euro;</span></header>")
                      .append("<div class=\"rating\" aria-label=\"4.8 stars\"><span>&#9733;&#9733;&#9733;&#9733;</span></div>")
                      .append("<footer><button type=\"button\" class=\"btn-add\" data-id=\"").append(i)
                      .append("\">Add to cart</button></footer></article>");
                }
                fragmentHtml = sb.toString();
                break;
            }
            case "chunked-text-32kb": {
                // Continuous text + entities spanning >50 scanner 616-char chunks into a single Text node
                final StringBuilder sb = new StringBuilder(34_000);
                sb.append("<div class=\"log-output\" data-stream=\"live\">");
                int line = 0;
                while (sb.length() < 32_768) {
                    sb.append("[2026-12-27 13:30:").append(line % 60)
                      .append("] INFO Worker-").append(line & 7)
                      .append(" processed batch &amp; verified checksum &#x2713; latency=1.42ms; ");
                    line++;
                }
                sb.append("</div>");
                fragmentHtml = sb.toString();
                break;
            }
            default:
                throw new IllegalArgumentException("Unknown fragmentType: " + fragmentType);
        }

        // Split fragmentHtml into 16 chunks for incremental document.write() evaluation
        final int chunkCount = 16;
        incrementalChunks = new String[chunkCount];
        final int step = Math.max(1, fragmentHtml.length() / chunkCount);
        int pos = 0;
        for (int i = 0; i < chunkCount; i++) {
            final int next = (i == chunkCount - 1) ? fragmentHtml.length() : Math.min(fragmentHtml.length(), pos + step);
            incrementalChunks[i] = fragmentHtml.substring(pos, next);
            pos = next;
        }
    }

    @Benchmark
    public DocumentFragment domFragmentFresh() throws Exception {
        final DOMFragmentParser parser = new DOMFragmentParser(HTML_ELEMENTS);
        final DocumentFragment fragment = ownerDocument.createDocumentFragment();
        parser.parse(new InputSource(new StringReader(fragmentHtml)), fragment);
        return fragment;
    }

    @Benchmark
    public DocumentFragment domFragmentReused() throws Exception {
        final DocumentFragment fragment = ownerDocument.createDocumentFragment();
        reusedFragmentParser.parse(new InputSource(new StringReader(fragmentHtml)), fragment);
        return fragment;
    }

    /**
     * Simulates HtmlUnit's {@code parseFragment} / {@code innerHTML} pipeline using
     * a fresh {@link HTMLConfiguration} with {@code FRAGMENT_CONTEXT_STACK}.
     */
    @Benchmark
    public int xniFragmentContextFresh() throws Exception {
        xniHandler.resetSink();
        final HTMLConfiguration parser =
                new HTMLConfiguration(new HTMLElements.HTMLElementsWithCache(HTML_ELEMENTS));
        parser.setFeature("http://cyberneko.org/html/features/augmentations", true);
        parser.setFeature("http://cyberneko.org/html/features/balance-tags/document-fragment", true);
        parser.setProperty(HTMLTagBalancer.FRAGMENT_CONTEXT_STACK, BODY_DIV_CONTEXT);
        parser.setDocumentHandler(xniHandler);
        parser.parse(new XMLInputSource(null, "fragment", null, new StringReader(fragmentHtml), "UTF-8"));
        return xniHandler.sink();
    }

    /**
     * Simulates {@code document.open(); document.write(...); document.close();} across 16 chunks.
     */
    @Benchmark
    public int incrementalDocumentWrite() throws Exception {
        xniHandler.resetSink();
        final HTMLConfiguration parser =
                new HTMLConfiguration(new HTMLElements.HTMLElementsWithCache(HTML_ELEMENTS));
        parser.setDocumentHandler(xniHandler);
        final HTMLScanner.IncrementalEvaluation eval = parser.startScriptCreatedParser("http://localhost/docwrite");
        for (final String chunk : incrementalChunks) {
            if (!chunk.isEmpty()) {
                eval.evaluate(chunk);
            }
        }
        parser.closeScriptCreatedParser(eval);
        return xniHandler.sink();
    }
}
