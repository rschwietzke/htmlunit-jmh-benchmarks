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
import java.util.ArrayList;
import java.util.List;

import org.htmlunit.cyberneko.HTMLElements;
import org.htmlunit.cyberneko.html.dom.HTMLDocumentImpl;
import org.htmlunit.cyberneko.parsers.DOMParser;
import org.htmlunit.cyberneko.xerces.dom.DocumentImpl;
import org.htmlunit.cyberneko.xerces.xni.parser.XMLInputSource;
import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Standalone verifier included in the benchmark uber-JAR to validate:
 * (1) identical parsed DOM structure/checksums between baseline and optimized branches, and
 * (2) live retained DOM heap footprint per document after full GC.
 */
public final class NekoRetainedHeapAndParityVerifier {

    private static final HTMLElements HTML_ELEMENTS = new HTMLElements();

    private NekoRetainedHeapAndParityVerifier() {
    }

    public static void main(final String[] args) throws Exception {
        runParityChecks();
        forceGc();

        System.out.println("\n=== Retained Live DOM Heap Footprint ===");
        measureRetained("small-xc-homepage.html (20 KB, HTMLDocumentImpl)",
                NekoBenchmarkSupport.loadResourceBytes("small-xc-homepage.html"), HTMLDocumentImpl.class, 80);
        measureRetained("wikipedia-de-hp.html (89 KB, HTMLDocumentImpl)",
                NekoBenchmarkSupport.loadResourceBytes("wikipedia-de-hp.html"), HTMLDocumentImpl.class, 40);
        measureRetained("puma-de-hp.html (487 KB, HTMLDocumentImpl)",
                NekoBenchmarkSupport.loadResourceBytes("puma-de-hp.html"), HTMLDocumentImpl.class, 10);
        measureRetained("puma-de-hp.html (487 KB, Core DocumentImpl)",
                NekoBenchmarkSupport.loadResourceBytes("puma-de-hp.html"), DocumentImpl.class, 10);
        measureRetained("attr-clean-quoted (100 KB, HTMLDocumentImpl)",
                NekoBenchmarkSupport.buildDocumentShapePayload("attr-clean-quoted"), HTMLDocumentImpl.class, 30);
        measureRetained("html-standard.html (15.1 MB, HTMLDocumentImpl)",
                NekoBenchmarkSupport.loadResourceBytes("html-standard.html"), HTMLDocumentImpl.class, 2);
    }

    private static void runParityChecks() throws Exception {
        final String[] files = {
            "simple.html",
            "small-xc-homepage.html",
            "wikipedia-de-hp.html",
            "puma-de-hp.html",
            "html-standard.html"
        };

        System.out.println("=== DOM Structural Parity Check ===");
        for (final String f : files) {
            final byte[] bytes = NekoBenchmarkSupport.loadResourceBytes(f);
            final DOMParser parser = new DOMParser(HTML_ELEMENTS, HTMLDocumentImpl.class);
            parser.parse(new XMLInputSource(null, f, null, new ByteArrayInputStream(bytes), "UTF-8"));
            final long[] stats = new long[4];
            walkDom(parser.getDocument(), stats);
            System.out.printf("%-24s elements=%7d  attrs=%7d  textNodes=%7d  checksum=%d%n",
                    f, stats[0], stats[1], stats[2], stats[3]);
        }

        final String[] shapes = {
            "attr-clean-quoted",
            "attr-entities-unquoted",
            "high-cardinality-names",
            "malformed-tag-balancing",
            "formatting-adoption-agency",
            "svg-and-namespaces",
            "script-style-comments-cdata",
            "entity-dense-text",
            "uppercase-legacy"
        };
        for (final String s : shapes) {
            final byte[] bytes = NekoBenchmarkSupport.buildDocumentShapePayload(s);
            final DOMParser parser = new DOMParser(HTML_ELEMENTS, HTMLDocumentImpl.class);
            parser.parse(new XMLInputSource(null, s, null, new ByteArrayInputStream(bytes), "UTF-8"));
            final long[] stats = new long[4];
            walkDom(parser.getDocument(), stats);
            System.out.printf("%-28s elements=%7d  attrs=%7d  textNodes=%7d  checksum=%d%n",
                    s, stats[0], stats[1], stats[2], stats[3]);
        }
    }

    private static void warmupOnce(final String label, final byte[] bytes,
            final Class<? extends DocumentImpl> docClass) throws Exception {
        final DOMParser warmup = new DOMParser(HTML_ELEMENTS, docClass);
        warmup.parse(new XMLInputSource(null, label, null, new ByteArrayInputStream(bytes), "UTF-8"));
    }

    private static void measureRetained(final String label, final byte[] bytes,
            final Class<? extends DocumentImpl> docClass, final int count) throws Exception {
        warmupOnce(label, bytes, docClass);
        forceGc();
        final long before = usedHeap();

        final List<Document> retained = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            final DOMParser p = new DOMParser(HTML_ELEMENTS, docClass);
            p.parse(new XMLInputSource(null, label, null, new ByteArrayInputStream(bytes), "UTF-8"));
            retained.add(p.getDocument());
        }

        forceGc();
        final long after = usedHeap();
        final double perDocKb = (after - before) / 1024.0 / count;
        final double ratio = (after - before) / (double) count / bytes.length;
        System.out.printf("%-48s count=%2d  retained/doc=%9.1f KB  (%.2fx raw HTML)  sink=%d%n",
                label, count, perDocKb, ratio, retained.get(0).getChildNodes().getLength());
        retained.clear();
    }

    private static void forceGc() throws InterruptedException {
        for (int i = 0; i < 6; i++) {
            System.gc();
            Thread.sleep(40);
        }
    }

    private static long usedHeap() {
        final Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    private static void walkDom(final Node node, final long[] stats) {
        final short type = node.getNodeType();
        if (type == Node.ELEMENT_NODE) {
            stats[0]++;
            stats[3] = stats[3] * 31 + node.getNodeName().hashCode();
            final NamedNodeMap attrs = node.getAttributes();
            if (attrs != null) {
                final int len = attrs.getLength();
                stats[1] += len;
                for (int i = 0; i < len; i++) {
                    final Node a = attrs.item(i);
                    stats[3] = stats[3] * 31 + a.getNodeName().hashCode() * 7 + a.getNodeValue().hashCode();
                }
            }
        }
        else if (type == Node.TEXT_NODE || type == Node.CDATA_SECTION_NODE) {
            stats[2]++;
            final String val = node.getNodeValue();
            if (val != null) {
                stats[3] = stats[3] * 31 + val.hashCode();
            }
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            walkDom(child, stats);
        }
    }
}
