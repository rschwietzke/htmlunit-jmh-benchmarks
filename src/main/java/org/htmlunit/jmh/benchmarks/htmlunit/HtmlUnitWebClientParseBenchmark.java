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
package org.htmlunit.jmh.benchmarks.htmlunit;

import java.net.URL;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import org.htmlunit.BrowserVersion;
import org.htmlunit.MockWebConnection;
import org.htmlunit.WebClient;
import org.htmlunit.html.HtmlPage;
import org.htmlunit.jmh.benchmarks.neko.NekoBenchmarkSupport;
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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

/**
 * End-to-end HtmlUnit {@link WebClient} HTML parsing benchmark (constructed with
 * {@code javaScriptEngineEnabled = false} and CSS disabled over an in-memory
 * {@link MockWebConnection}) measuring the direct impact of {@code neko-htmlunit}
 * optimizations on {@code WebClient.getPage(URL)} and {@code HtmlPage} DOM building.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 4, time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 2, timeUnit = TimeUnit.SECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms2g", "-Xmx2g", "-XX:+AlwaysPreTouch"})
public class HtmlUnitWebClientParseBenchmark {

    @Param({
        "simple.html",
        "small-xc-homepage.html",
        "wikipedia-de-hp.html",
        "puma-de-hp.html"
    })
    String fileName;

    private WebClient webClient;
    private URL fixedUtf8Url;
    private URL tentativeCharsetUrl;

    @Setup(Level.Trial)
    public void setup() throws Exception {
        final byte[] htmlBytes = NekoBenchmarkSupport.loadResourceBytes(fileName);

        fixedUtf8Url = new URL("http://localhost/fixed/" + fileName);
        tentativeCharsetUrl = new URL("http://localhost/tentative/" + fileName);

        final MockWebConnection conn = new MockWebConnection();
        conn.setDefaultResponse("", 200, "OK", "text/html");
        conn.setResponse(fixedUtf8Url, htmlBytes, 200, "OK",
                "text/html; charset=utf-8", Collections.emptyList());
        conn.setResponse(tentativeCharsetUrl, htmlBytes, 200, "OK",
                "text/html", Collections.emptyList());

        webClient = new WebClient(BrowserVersion.CHROME, false, null, -1);
        webClient.getOptions().setCssEnabled(false);
        webClient.getOptions().setDownloadImages(false);
        webClient.getOptions().setHistorySizeLimit(0);
        webClient.getOptions().setHistoryPageCacheLimit(0);
        webClient.setWebConnection(conn);
    }

    @TearDown(Level.Trial)
    public void tearDown() {
        if (webClient != null) {
            webClient.close();
        }
    }

    @Benchmark
    public HtmlPage webClientGetPageFixedUtf8() throws Exception {
        final HtmlPage page = webClient.getPage(fixedUtf8Url);
        page.cleanUp();
        return page;
    }

    @Benchmark
    public HtmlPage webClientGetPageTentativeCharset() throws Exception {
        final HtmlPage page = webClient.getPage(tentativeCharsetUrl);
        page.cleanUp();
        return page;
    }
}
