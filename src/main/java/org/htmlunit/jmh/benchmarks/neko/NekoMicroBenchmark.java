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

import java.net.URL;
import java.util.concurrent.TimeUnit;

import org.htmlunit.BrowserVersion;
import org.htmlunit.MockWebConnection;
import org.htmlunit.WebClient;
import org.htmlunit.cyberneko.HTMLConfiguration;
import org.htmlunit.cyberneko.HTMLElements;
import org.htmlunit.cyberneko.html.dom.HTMLDocumentImpl;
import org.htmlunit.cyberneko.parsers.DOMParser;
import org.htmlunit.cyberneko.parsers.SAXParser;
import org.htmlunit.cyberneko.xerces.util.StandardEncodingTranslator;
import org.htmlunit.html.HtmlElement;
import org.htmlunit.html.HtmlPage;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;
import org.w3c.dom.Element;

/**
 * Targeted microbenchmarks for parser/configuration instantiation overhead,
 * {@code HTMLElements.Element.closes(short)} bitmask lookup, {@code StandardEncodingTranslator}
 * label resolution, {@code HTMLDocumentImpl} element/attribute DOM creation, and
 * HtmlUnit's {@code DomNode.parseHtmlSnippet(String)}.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 4, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 2, timeUnit = TimeUnit.SECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms1g", "-Xmx1g", "-XX:+AlwaysPreTouch"})
public class NekoMicroBenchmark {

    private static final HTMLElements SHARED_ELEMENTS = new HTMLElements();

    private static final String[] COMMON_TAGS = {
        "div", "span", "p", "a", "li", "ul", "td", "tr", "tbody", "table",
        "input", "button", "form", "label", "select", "option", "img", "script",
        "style", "meta", "link", "section", "article", "header", "footer"
    };

    private static final String[] ENCODING_LABELS = {
        "UTF-8", "utf-8", "  utf-8  ", "windows-1252", "ISO-8859-1",
        "iso-8859-15", "Shift_JIS", "UTF-16LE", "us-ascii", "gb18030"
    };

    private HTMLElements.Element[] resolvedElements;
    private short[] resolvedCodes;

    private WebClient webClient;
    private HtmlElement snippetContainer;
    private String componentSnippet;

    @Setup(Level.Trial)
    public void setup() throws Exception {
        resolvedElements = new HTMLElements.Element[COMMON_TAGS.length];
        resolvedCodes = new short[COMMON_TAGS.length];
        for (int i = 0; i < COMMON_TAGS.length; i++) {
            resolvedElements[i] = SHARED_ELEMENTS.getElement(COMMON_TAGS[i]);
            resolvedCodes[i] = resolvedElements[i].code;
        }

        final URL hostUrl = new URL("http://localhost/snippet-host.html");
        final MockWebConnection conn = new MockWebConnection();
        conn.setResponse(hostUrl,
                "<!DOCTYPE html><html><head><meta charset='utf-8'></head><body><div id='slot'></div></body></html>",
                "text/html; charset=utf-8");

        webClient = new WebClient(BrowserVersion.CHROME);
        webClient.getOptions().setJavaScriptEnabled(false);
        webClient.getOptions().setCssEnabled(false);
        webClient.getOptions().setDownloadImages(false);
        webClient.setWebConnection(conn);

        final HtmlPage hostPage = webClient.getPage(hostUrl);
        snippetContainer = hostPage.getHtmlElementById("slot");

        final StringBuilder sb = new StringBuilder(1500);
        for (int i = 0; i < 5; i++) {
            sb.append("<div class=\"card\" data-idx=\"").append(i)
              .append("\"><h4>Product ").append(i)
              .append("</h4><p class=\"desc\">Fast HTML snippet parsing &amp; DOM creation</p></div>");
        }
        componentSnippet = sb.toString();
    }

    @TearDown(Level.Trial)
    public void tearDown() {
        if (webClient != null) {
            webClient.close();
        }
    }

    @Benchmark
    public HTMLElements instantiateHTMLElements() {
        return new HTMLElements();
    }

    @Benchmark
    public HTMLConfiguration instantiateHTMLConfigurationWithCache() {
        return new HTMLConfiguration(new HTMLElements.HTMLElementsWithCache(SHARED_ELEMENTS));
    }

    @Benchmark
    public SAXParser instantiateSAXParser() {
        return new SAXParser(SHARED_ELEMENTS);
    }

    @Benchmark
    public DOMParser instantiateDOMParser() {
        return new DOMParser(SHARED_ELEMENTS, HTMLDocumentImpl.class);
    }

    @Benchmark
    public int elementClosesMatrix() {
        int closedCount = 0;
        final HTMLElements.Element[] elems = resolvedElements;
        final short[] codes = resolvedCodes;
        for (int i = 0; i < elems.length; i++) {
            final HTMLElements.Element e = elems[i];
            for (int j = 0; j < codes.length; j++) {
                if (e.closes(codes[j])) {
                    closedCount++;
                }
            }
        }
        return closedCount;
    }

    @Benchmark
    public void encodingLabelLookup(final Blackhole bh) {
        final StandardEncodingTranslator translator = StandardEncodingTranslator.INSTANCE;
        for (final String label : ENCODING_LABELS) {
            bh.consume(translator.encodingNameFromLabel(label));
        }
    }

    @Benchmark
    public HTMLDocumentImpl htmlDomCreateElementsAndAttributes() {
        final HTMLDocumentImpl doc = new HTMLDocumentImpl();
        final Element root = doc.createElement("div");
        doc.appendChild(root);
        for (int i = 0; i < COMMON_TAGS.length; i++) {
            final Element child = doc.createElement(COMMON_TAGS[i]);
            child.setAttribute("id", "node-" + i);
            child.setAttribute("class", "item primary active");
            child.setAttribute("data-index", "42");
            child.setAttribute("aria-hidden", "false");
            root.appendChild(child);
        }
        return doc;
    }

    @Benchmark
    public HtmlElement htmlUnitParseSnippet1_5KB() throws Exception {
        snippetContainer.removeAllChildren();
        snippetContainer.parseHtmlSnippet(componentSnippet);
        return snippetContainer;
    }
}
