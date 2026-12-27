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

import org.htmlunit.cyberneko.HTMLElements;
import org.htmlunit.cyberneko.HTMLScanner;
import org.htmlunit.cyberneko.html.dom.HTMLDocumentImpl;
import org.htmlunit.cyberneko.parsers.DOMParser;
import org.htmlunit.cyberneko.parsers.SAXParser;
import org.htmlunit.cyberneko.xerces.xni.parser.XMLInputSource;
import org.htmlunit.jmh.benchmarks.neko.NekoBenchmarkSupport.EncodingPayload;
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
import org.w3c.dom.Document;

/**
 * Benchmarks character decoding, BOM detection, {@code PlaybackInputStream} buffering,
 * and early vs late {@code <meta charset="...">} stream rewind/playback across ~64 KB HTML payloads.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 4, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 2, timeUnit = TimeUnit.SECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms1g", "-Xmx1g", "-XX:+AlwaysPreTouch"})
public class NekoEncodingAndCharsetBenchmark {

    private static final HTMLElements HTML_ELEMENTS = new HTMLElements();

    @Param({
        "utf8-ascii",
        "utf8-multibyte",
        "windows-1252",
        "iso-8859-1",
        "iso-8859-15",
        "utf-16be-bom",
        "meta-switch-early-200b",
        "meta-switch-late-4kb",
        "meta-switch-late-16kb"
    })
    String scenario;

    private EncodingPayload payload;
    private SinkSaxHandler saxHandler;
    private SAXParser saxTentativeCharset;
    private SAXParser saxFixedCharset;
    private DOMParser domTentativeCharset;

    @Setup(Level.Trial)
    public void setup() throws Exception {
        payload = NekoBenchmarkSupport.buildEncodingPayload(scenario);
        saxHandler = new SinkSaxHandler();

        saxTentativeCharset = new SAXParser(HTML_ELEMENTS);
        saxTentativeCharset.setContentHandler(saxHandler);
        saxTentativeCharset.setProperty("http://xml.org/sax/properties/lexical-handler", saxHandler);

        saxFixedCharset = new SAXParser(HTML_ELEMENTS);
        saxFixedCharset.setFeature(HTMLScanner.IGNORE_SPECIFIED_CHARSET, payload.fixedCharset());
        saxFixedCharset.setContentHandler(saxHandler);
        saxFixedCharset.setProperty("http://xml.org/sax/properties/lexical-handler", saxHandler);

        domTentativeCharset = new DOMParser(HTML_ELEMENTS, HTMLDocumentImpl.class);
    }

    @Benchmark
    public int saxTentativeEncoding() throws Exception {
        saxHandler.resetSink();
        saxTentativeCharset.parse(new XMLInputSource(
                null, scenario, null, new ByteArrayInputStream(payload.bytes()), payload.declaredEncoding()));
        return saxHandler.sink();
    }

    @Benchmark
    public int saxFixedOrSniffedEncoding() throws Exception {
        saxHandler.resetSink();
        saxFixedCharset.parse(new XMLInputSource(
                null, scenario, null, new ByteArrayInputStream(payload.bytes()), payload.declaredEncoding()));
        return saxHandler.sink();
    }

    @Benchmark
    public Document domTentativeEncoding() throws Exception {
        domTentativeCharset.parse(new XMLInputSource(
                null, scenario, null, new ByteArrayInputStream(payload.bytes()), payload.declaredEncoding()));
        return domTentativeCharset.getDocument();
    }
}
