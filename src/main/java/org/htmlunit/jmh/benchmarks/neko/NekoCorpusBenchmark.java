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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.htmlunit.cyberneko.HTMLElements;
import org.htmlunit.cyberneko.html.dom.HTMLDocumentImpl;
import org.htmlunit.cyberneko.parsers.DOMFragmentParser;
import org.htmlunit.cyberneko.parsers.DOMParser;
import org.htmlunit.cyberneko.parsers.SAXParser;
import org.htmlunit.cyberneko.xerces.xni.parser.XMLInputSource;
import org.htmlunit.jmh.benchmarks.neko.NekoBenchmarkSupport.SinkSaxHandler;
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
import org.openjdk.jmh.infra.Blackhole;
import org.w3c.dom.DocumentFragment;
import org.xml.sax.InputSource;

/**
 * JMH benchmark over the full 990-file {@code htmlunit-neko} regression test corpus
 * preloaded into RAM, validating fresh vs reused DOM, reused SAX, and reused
 * {@link DOMFragmentParser} performance across hundreds of edge-case HTML files.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 4, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 3, timeUnit = TimeUnit.SECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms1g", "-Xmx1g", "-XX:+AlwaysPreTouch"})
public class NekoCorpusBenchmark {

    private static final HTMLElements HTML_ELEMENTS = new HTMLElements();

    @Param({"../htmlunit-neko/src/test/resources/org/htmlunit/cyberneko/testfiles"})
    String corpusDir;

    private byte[][] rawFiles;
    private String[] utf8Strings;
    private String[] names;

    private DOMParser reusedDom;
    private SAXParser reusedSax;
    private SinkSaxHandler saxHandler;
    private DOMFragmentParser reusedFragmentParser;
    private HTMLDocumentImpl fragmentOwnerDoc;

    @Setup(Level.Trial)
    public void setup() throws Exception {
        final Path root = Path.of(corpusDir);
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("Corpus directory does not exist: " + root);
        }
        final List<Path> htmlPaths = new ArrayList<>(1024);
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().endsWith(".html"))
                .sorted(Comparator.comparing(Path::toString))
                .forEach(htmlPaths::add);
        }
        rawFiles = new byte[htmlPaths.size()][];
        utf8Strings = new String[htmlPaths.size()];
        names = new String[htmlPaths.size()];
        for (int i = 0; i < htmlPaths.size(); i++) {
            final Path p = htmlPaths.get(i);
            rawFiles[i] = Files.readAllBytes(p);
            utf8Strings[i] = new String(rawFiles[i], StandardCharsets.UTF_8);
            names[i] = p.getFileName().toString();
        }

        reusedDom = new DOMParser(HTML_ELEMENTS, HTMLDocumentImpl.class);
        saxHandler = new SinkSaxHandler();
        reusedSax = new SAXParser(HTML_ELEMENTS);
        reusedSax.setContentHandler(saxHandler);
        reusedSax.setProperty("http://xml.org/sax/properties/lexical-handler", saxHandler);
        reusedFragmentParser = new DOMFragmentParser(HTML_ELEMENTS);
        fragmentOwnerDoc = new HTMLDocumentImpl();
    }

    @Benchmark
    public void corpusDomFresh(final Blackhole bh) throws Exception {
        for (int i = 0; i < rawFiles.length; i++) {
            final DOMParser parser = new DOMParser(HTML_ELEMENTS, HTMLDocumentImpl.class);
            parser.parse(new XMLInputSource(null, names[i], null, new ByteArrayInputStream(rawFiles[i]), null));
            bh.consume(parser.getDocument());
        }
    }

    @Benchmark
    public void corpusDomReused(final Blackhole bh) throws Exception {
        for (int i = 0; i < rawFiles.length; i++) {
            reusedDom.parse(new XMLInputSource(null, names[i], null, new ByteArrayInputStream(rawFiles[i]), null));
            bh.consume(reusedDom.getDocument());
        }
    }

    @Benchmark
    public int corpusSaxReused() throws Exception {
        saxHandler.resetSink();
        for (int i = 0; i < rawFiles.length; i++) {
            reusedSax.parse(new XMLInputSource(null, names[i], null, new ByteArrayInputStream(rawFiles[i]), null));
        }
        return saxHandler.sink();
    }

    @Benchmark
    public void corpusFragmentReused(final Blackhole bh) throws Exception {
        for (int i = 0; i < utf8Strings.length; i++) {
            final DocumentFragment fragment = fragmentOwnerDoc.createDocumentFragment();
            reusedFragmentParser.parse(new InputSource(new StringReader(utf8Strings[i])), fragment);
            bh.consume(fragment);
        }
    }
}
