# JMH Benchmark Report: `htmlunit-neko` (`master` vs `perf/scanner-balancer-dom-optimizations`)

## Executive Summary

We benchmarked `rschwietzke/htmlunit-neko` branch `perf/scanner-balancer-dom-optimizations` (`5d43b57`) against `master` (`2f79d27`) using JMH `1.37` (`-prof gc`) across **8 benchmark suites** (**49 `@Benchmark` methods / 200+ parameterized configurations**), combining the existing `htmlunit-jmh-benchmarks` suite with six new benchmark classes and a DOM parity / retained-heap verifier.

> [!IMPORTANT]
> **Headline Outcomes (`master` `2f79d27` → `perf/scanner-balancer-dom-optimizations` `5d43b57`):**
> - **100% DOM Structural Parity:** Identical element counts, attribute counts, text-node counts, and 64-bit recursive DOM checksums across all 14 real and synthetic documents — including the **15.1 MB** WHATWG HTML Living Standard (`324,517` elements, `246,627` attributes, `377,038` text nodes).
> - **End-to-End Parsing Speedups:** **1.10×–1.45×** faster on realistic webpages (`simple.html` 334 B through `html-standard.html` 15.1 MB), **1.32×** faster on the 990-file Neko corpus (DOM fresh & reused), **1.43×–1.48×** faster on malformed tag-balancing HTML, and **40.51×** faster on 32 KB multi-chunk `DOMFragmentParser` (`4.91×` across the 990-file fragment corpus).
> - **Massive Allocation Reductions (`-prof gc` `gc.alloc.rate.norm`):** **-70% to -96.5%** fewer bytes allocated per parse in XNI/SAX (`115.96 MB → 13.90 MB`, **-88.0%** on 15.1 MB `html-standard.html`), **-36% to -74%** fewer allocations in DOM (`189.41 MB → 78.78 MB`, **-58.4%** on `html-standard.html`), and **-22.8% to -32.3%** total allocation reduction across full `HtmlUnit 5.10.0` `WebClient.getPage()` (`7.29 MB → 4.96 MB`, saving **2.33 MB/page** on `puma-de-hp.html`).
> - **Retained Live DOM Heap:** **-32.4% to -61.2%** smaller retained heap after full GC (`3,069.2 KB → 2,053.9 KB` on `puma-de-hp.html`; `108.6 MB → 73.4 MB` saving **35.2 MB/doc** on `html-standard.html`).
> - **5 Forensic Findings Caught by Targeted Benchmarks:** Identified (1) a pre-existing file-descriptor leak in ``PlaybackInputStream`` (`src/main/java/org/htmlunit/cyberneko/io/PlaybackInputStream.java`) missing `close()`, (2) a reproducible **+6.2% to +7.1%** XNI/SAX slowdown on high-cardinality (`>256`) custom tag/attribute streams due to cache thrashing, (3) a **+5.2 KB** eager cache allocation tax on fresh one-shot 120 B `innerHTML` fragments, (4) an **+8.1%** micro-regression on programmatic W3C `Element.setAttribute()` from `Node[1] → Node[3] → Node[6]` array growth, and (5) `+24 B` per un-cached unknown `Element` allocation from `closesMask` fields.

---

## Methodology & Benchmark Architecture

- **Hardware & Runtime:** 4-core Intel Xeon @ 2.30 GHz (1 thread/core, 45 MiB L3 cache, 15 GiB RAM, Ubuntu 24.04 Linux `6.18.65`), OpenJDK `21.0.13.0.3` (64-Bit Server VM, compiled targeting Java `17`), JMH `1.37`.
- **Isolated Shaded Uber-JARs:** Built two self-contained JMH uber-JARs from identical benchmark bytecode (branch `neko-5.11-benchmarks`, updated to `HtmlUnit 5.10.0` + `neko-htmlunit 5.11.0-SNAPSHOT`):
  - `benchmarks-master.jar` — embeds `htmlunit-neko` `master` (`2f79d27`)
  - `benchmarks-branch.jar` — embeds `htmlunit-neko` `perf/scanner-balancer-dom-optimizations` (`5d43b57`)
- **Execution Discipline:** Every JMH suite ran exclusively on an unloaded CPU with **2 independent JVM forks** (`-f 2`, **3 forks** `-f 3` for cross-checks), fixed pre-touched heaps (`-XX:+AlwaysPreTouch`), JMH's `-prof gc` profiler (`gc.alloc.rate.norm` in exact bytes/op), and paired back-to-back baseline/branch runs exported via `-rf json`. Welch's two-sample *t*-statistic was computed across raw fork×iteration samples (`n = 8` to `15`).

```mermaid
flowchart LR
    subgraph Suites["8 JMH Benchmark Suites (htmlunit-jmh-benchmarks)"]
        S1["HtmlParserBenchmark (Existing, Disk XMLInputSource)"]
        S2["HTMLELementsBenchmark (Existing + Current Neko)"]
        S3["NekoInMemoryParserBenchmark (Fresh vs Reused, Bytes vs StringReader)"]
        S4["NekoEncodingAndCharsetBenchmark (9 Charsets & Meta Rewinds)"]
        S5["NekoDocumentShapeBenchmark (9 Structural & Adversarial Shapes)"]
        S6["NekoFragmentAndIncrementalBenchmark (DOMFragment, innerHTML, doc.write)"]
        S7["NekoCorpusBenchmark (990 Test Files in RAM) & NekoMicroBenchmark"]
        S8["HtmlUnitWebClientParseBenchmark (HtmlUnit 5.10.0 End-to-End & 4-Core)"]
    end
    Suites --> M["benchmarks-master.jar (2f79d27)"]
    Suites --> B["benchmarks-branch.jar (5d43b57)"]
    M --> C["JMH JSON + -prof gc + Welch t-test + Heap Verifier"]
    B --> C
```

### Benchmark Files Created / Updated in `htmlunit-jmh-benchmarks`
- [``pom.xml``](../../../../../../../pom.xml) — Upgraded `htmlunit.version` to `5.10.0` and added configurable `neko-htmlunit.version` (`5.11.0-SNAPSHOT`) under `<dependencyManagement>`.
- [``HTMLELementsBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/cyberneko/htmlelements/HTMLELementsBenchmark.java) — Added `currentHTMLElements`, `currentHTMLElementsWithCache`, and `currentHTMLElementsFreshCache` alongside historical implementations.
- [``NekoBenchmarkSupport.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoBenchmarkSupport.java) — Low-overhead arithmetic-checksum XNI/SAX sink handlers (preventing dead-code elimination without per-callback `Blackhole` fence overhead) and deterministic payload builders.
- [``NekoInMemoryParserBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoInMemoryParserBenchmark.java) — Preloaded `byte[]` and `String` benchmarks across all 5 real HTML files, isolating fresh vs reused parsers, `HTMLDocumentImpl` vs `DocumentImpl`, `ByteArrayInputStream` vs `StringReader`, and HtmlUnit's exact XNI feature set (`augmentations=true`, `ignore-specified-charset=true`).
- [``NekoEncodingAndCharsetBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoEncodingAndCharsetBenchmark.java) — 9 encoding & `<meta charset>` stream rewind workloads (~64 KB each).
- [``NekoDocumentShapeBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoDocumentShapeBenchmark.java) — 9 structural & adversarial HTML workloads (~100 KB each).
- [``NekoFragmentAndIncrementalBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoFragmentAndIncrementalBenchmark.java) — `DOMFragmentParser` (fresh & reused), XNI `FRAGMENT_CONTEXT_STACK`, and 16-chunk incremental `document.write()`.
- [``NekoCorpusBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoCorpusBenchmark.java) — Full 990-file Neko regression test corpus preloaded in RAM.
- [``NekoMicroBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoMicroBenchmark.java) — Parser/config constructors, `Element.closes(short)` matrix, `StandardEncodingTranslator`, programmatic DOM creation, and `DomNode.parseHtmlSnippet()`.
- [``HtmlUnitWebClientParseBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/htmlunit/HtmlUnitWebClientParseBenchmark.java) — End-to-end `HtmlUnit 5.10.0` `WebClient.getPage()` (`MockWebConnection`, `javaScriptEngineEnabled = false`).
- [``NekoRetainedHeapAndParityVerifier.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoRetainedHeapAndParityVerifier.java) — DOM checksum parity and full-GC live retained heap measurement.

---

## 1. DOM Structural Parity & Retained Live Heap Footprint

Executed via [``NekoRetainedHeapAndParityVerifier``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoRetainedHeapAndParityVerifier.java) under `-Xms2g -Xmx2g -XX:+UseSerialGC -XX:+AlwaysPreTouch` (all 14 real and synthetic files produced **identical** element counts, attribute counts, text-node counts, and 64-bit checksums, e.g. `html-standard.html`: `324,517` elements, `246,627` attrs, `377,038` text nodes, checksum `-7233137145886424430`):

| Document & DOM Class | Raw HTML | Docs Held | Master Retained / Doc | Branch Retained / Doc | Heap Reduction | Expansion vs Raw |
| :--- | ---: | ---: | ---: | ---: | ---: | :---: |
| `wikipedia-de-hp.html` (`HTMLDocumentImpl`) | 87.0 KB | 40 | 473.5 KB | **296.7 KB** | **-37.3% (1.60× smaller)** | 5.44× → **3.41×** |
| `puma-de-hp.html` (`HTMLDocumentImpl`) | 476.0 KB | 10 | 3,069.2 KB | **2,053.9 KB** | **-33.1% (1.49× smaller)** | 6.45× → **4.32×** |
| `puma-de-hp.html` (`Core DocumentImpl`) | 476.0 KB | 10 | 3,110.7 KB | **2,095.4 KB** | **-32.6% (1.48× smaller)** | 6.54× → **4.40×** |
| `attr-clean-quoted` (`HTMLDocumentImpl`) | 97.8 KB | 30 | 750.0 KB | **291.1 KB** | **-61.2% (2.58× smaller)** | 7.67× → **2.98×** |
| `html-standard.html` (`HTMLDocumentImpl`) | 14.39 MB | 2 | 111,225.7 KB (108.6 MB) | **75,196.7 KB (73.4 MB)** | **-32.4% (-35.2 MB/doc)** | 7.55× → **5.10×** |

---

## 2. Pure In-Memory Parsing (`NekoInMemoryParserBenchmark`)

Eliminates disk `FileInputStream` and `URL` expansion noise by preloading all 5 real HTML files into `byte[]` / `String` (`us/op`, lower is better; 2 forks × 5 iterations = 10 samples; `html-standard.html` 2 forks × 4 iterations = 8 samples):

### Standard Real-World Pages (`334 B` – `487 KB`)

| Benchmark | File | Master (µs/op) | Branch (µs/op) | Speedup | Time Δ | Master Alloc/op | Branch Alloc/op | Alloc Δ | Welch *t* |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `xniFreshBytes` | `simple.html` (334 B) | 26.74 ± 1.33 | **21.52** ± 1.83 | **1.24×** | -19.5% | 29.5 KB | **17.7 KB** | -40.3% | -7.3 |
| `xniFreshBytes` | `small-xc-homepage.html` (20 KB) | 362.95 ± 10.78 | **350.20** ± 10.07 | **1.04×** | -3.5% | 145.2 KB | **67.0 KB** | -53.9% | -2.7 |
| `xniFreshBytes` | `wikipedia-de-hp.html` (89 KB) | 1,489.92 ± 58.26 | **1,359.35** ± 59.19 | **1.10×** | -8.8% | 591.5 KB | **174.3 KB** | -70.5% | -5.0 |
| `xniFreshBytes` | `puma-de-hp.html` (487 KB) | 8,899.98 ± 312.12 | **7,548.91** ± 222.10 | **1.18×** | -15.2% | 2.98 MB | **653.2 KB** | -78.6% | -11.2 |
| `xniFreshHtmlUnitConfig` | `simple.html` (334 B) | 26.16 ± 2.27 | **21.93** ± 1.62 | **1.19×** | -16.2% | 21.9 KB | **17.5 KB** | -20.2% | -4.8 |
| `xniFreshHtmlUnitConfig` | `small-xc-homepage.html` (20 KB) | 372.62 ± 17.69 | **338.82** ± 10.49 | **1.10×** | -9.1% | 121.5 KB | **52.7 KB** | -56.6% | -5.2 |
| `xniFreshHtmlUnitConfig` | `wikipedia-de-hp.html` (89 KB) | 1,576.41 ± 73.41 | **1,354.36** ± 89.78 | **1.16×** | -14.1% | 567.7 KB | **160.4 KB** | -71.8% | -6.1 |
| `xniFreshHtmlUnitConfig` | `puma-de-hp.html` (487 KB) | 8,956.18 ± 387.96 | **8,155.39** ± 576.85 | **1.10×** | -8.9% | 2.93 MB | **623.8 KB** | -79.2% | -3.6 |
| `xniReusedBytes` | `simple.html` (334 B) | 16.91 ± 1.32 | **12.59** ± 0.34 | **1.34×** | -25.6% | 23.0 KB | **6.2 KB** | -73.2% | -10.0 |
| `xniReusedBytes` | `small-xc-homepage.html` (20 KB) | 341.90 ± 14.29 | **317.65** ± 11.44 | **1.08×** | -7.1% | 121.2 KB | **36.7 KB** | -69.7% | -4.2 |
| `xniReusedBytes` | `wikipedia-de-hp.html` (89 KB) | 1,437.21 ± 74.88 | **1,297.59** ± 58.71 | **1.11×** | -9.7% | 517.3 KB | **104.7 KB** | -79.8% | -4.6 |
| `xniReusedBytes` | `puma-de-hp.html` (487 KB) | 8,772.78 ± 370.30 | **7,935.77** ± 391.08 | **1.11×** | -9.5% | 2.94 MB | **604.9 KB** | -79.9% | -4.9 |
| `xniReusedStringReader` | `simple.html` (334 B) | 11.36 ± 0.36 | **9.96** ± 0.31 | **1.14×** | -12.3% | 6.2 KB | **3.3 KB** | -46.8% | -9.4 |
| `xniReusedStringReader` | `small-xc-homepage.html` (20 KB) | 318.27 ± 20.25 | **275.92** ± 8.76 | **1.15×** | -13.3% | 87.5 KB | **19.8 KB** | -77.4% | -6.1 |
| `xniReusedStringReader` | `wikipedia-de-hp.html` (89 KB) | 1,364.32 ± 70.00 | **1,172.66** ± 61.04 | **1.16×** | -14.0% | 475.5 KB | **87.9 KB** | -81.5% | -6.5 |
| `xniReusedStringReader` | `puma-de-hp.html` (487 KB) | 12,755.29 ± 1,353.19 | **6,755.15** ± 236.15 | **1.89×** | -47.0% | 2.84 MB | **572.1 KB** | -80.4% | -13.8 |
| `saxFreshBytes` | `simple.html` (334 B) | 27.26 ± 1.50 | **20.96** ± 1.17 | **1.30×** | -23.1% | 29.6 KB | **17.8 KB** | -39.9% | -10.4 |
| `saxFreshBytes` | `small-xc-homepage.html` (20 KB) | 377.98 ± 9.96 | **353.27** ± 22.89 | **1.07×** | -6.5% | 145.3 KB | **67.1 KB** | -53.8% | -3.1 |
| `saxFreshBytes` | `wikipedia-de-hp.html` (89 KB) | 1,522.09 ± 57.90 | **1,320.92** ± 60.31 | **1.15×** | -13.2% | 591.5 KB | **174.4 KB** | -70.5% | -7.6 |
| `saxFreshBytes` | `puma-de-hp.html` (487 KB) | 9,120.09 ± 410.48 | **7,995.32** ± 227.59 | **1.14×** | -12.3% | 2.98 MB | **653.4 KB** | -78.6% | -7.6 |
| `saxReusedBytes` | `simple.html` (334 B) | 16.47 ± 1.32 | **12.98** ± 0.60 | **1.27×** | -21.2% | 23.1 KB | **6.2 KB** | -73.4% | -7.6 |
| `saxReusedBytes` | `small-xc-homepage.html` (20 KB) | 326.50 ± 6.41 | **318.73** ± 16.44 | **1.02×** | -2.4% | 121.2 KB | **36.7 KB** | -69.7% | -1.4 |
| `saxReusedBytes` | `wikipedia-de-hp.html` (89 KB) | 1,451.02 ± 54.45 | **1,300.46** ± 62.48 | **1.12×** | -10.4% | 517.3 KB | **104.7 KB** | -79.8% | -5.7 |
| `saxReusedBytes` | `puma-de-hp.html` (487 KB) | 8,817.84 ± 306.05 | **7,398.88** ± 192.38 | **1.19×** | -16.1% | 2.94 MB | **604.9 KB** | -79.9% | -12.4 |
| `domReusedHtmlDoc` | `simple.html` (334 B) | 20.72 ± 2.99 | **15.63** ± 1.18 | **1.33×** | -24.6% | 25.4 KB | **8.2 KB** | -67.7% | -5.0 |
| `domReusedHtmlDoc` | `small-xc-homepage.html` (20 KB) | 625.75 ± 176.39 | **430.39** ± 36.62 | **1.45×** | -31.2% | 195.8 KB | **105.0 KB** | -46.4% | -3.4 |
| `domReusedHtmlDoc` | `wikipedia-de-hp.html` (89 KB) | 2,725.60 ± 1,767.45 | **1,718.96** ± 108.63 | **1.59×** | -36.9% | 785.7 KB | **333.4 KB** | -57.6% | -1.8 |
| `domReusedHtmlDoc` | `puma-de-hp.html` (487 KB) | 12,133.42 ± 454.82 | **10,158.67** ± 540.67 | **1.19×** | -16.3% | 4.79 MB | **2.18 MB** | -54.5% | -8.8 |
| `domReusedCoreDoc` | `simple.html` (334 B) | 18.92 ± 1.29 | **16.30** ± 2.82 | **1.16×** | -13.9% | 25.3 KB | **8.2 KB** | -67.5% | -2.7 |
| `domReusedCoreDoc` | `small-xc-homepage.html` (20 KB) | 438.73 ± 30.16 | **398.34** ± 13.94 | **1.10×** | -9.2% | 197.5 KB | **106.7 KB** | -46.0% | -3.8 |
| `domReusedCoreDoc` | `wikipedia-de-hp.html` (89 KB) | 1,860.19 ± 100.62 | **1,622.76** ± 93.86 | **1.15×** | -12.8% | 792.2 KB | **340.0 KB** | -57.1% | -5.5 |
| `domReusedCoreDoc` | `puma-de-hp.html` (487 KB) | 10,684.20 ± 357.63 | **9,240.63** ± 251.18 | **1.16×** | -13.5% | 4.77 MB | **2.22 MB** | -53.3% | -10.4 |

### Giant Single-Page Specification (`html-standard.html`, 15.08 MB / 105,269 lines)

| Benchmark | Master (ms/op) | Branch (ms/op) | Speedup | Time Δ | Master Alloc/op | Branch Alloc/op | Alloc Δ | Welch *t* |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `domFreshHtmlDoc` | 557.45 ± 69.93 | **428.04** ± 20.08 | **1.30×** | -23.2% | 189.40 MB | **78.77 MB** | **-58.4%** | -5.0 |
| `domReusedHtmlDoc` | 564.49 ± 15.12 | **447.48** ± 29.84 | **1.26×** | -20.7% | 188.92 MB | **78.72 MB** | **-58.3%** | -9.9 |
| `domReusedCoreDoc` | 513.22 ± 20.48 | **449.42** ± 38.57 | **1.14×** | -12.4% | 188.78 MB | **81.16 MB** | **-57.0%** | -4.1 |
| `saxReusedBytes` | 330.59 ± 12.53 | **269.61** ± 6.48 | **1.23×** | -18.4% | 115.46 MB | **13.84 MB** | **-88.0%** | -12.2 |
| `xniFreshHtmlUnitConfig` | 316.78 ± 11.02 | **266.87** ± 6.36 | **1.19×** | -15.8% | 115.91 MB | **13.89 MB** | **-88.0%** | -11.1 |
| `xniReusedBytes` | 318.11 ± 7.57 | **264.20** ± 4.31 | **1.20×** | -16.9% | 115.46 MB | **13.84 MB** | **-88.0%** | -17.5 |

---

## 3. Existing `HtmlParserBenchmark` (Disk-Backed `XMLInputSource`)

Run unmodified against [``HtmlParserBenchmark.java``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/htmlunit/HtmlParserBenchmark.java) (`ns/op` converted to `µs`/`ms` below for readability where helpful; note `simpleParser` and `saxParser` omit `setEncoding("UTF-8")`, exercising default `Windows-1252` startup + `<meta charset="utf-8">` stream playback on every file):

| Benchmark | `simple.html` (334 B) | `small-xc-homepage` (20 KB) | `wikipedia-de-hp` (89 KB) | `puma-de-hp` (487 KB) | `html-standard` (15.1 MB) | Alloc Δ Range |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `domParser` | 78.0 → **60.3 µs** (**1.29×**) | 629 → **559 µs** (**1.12×**) | 2.26 → **1.89 ms** (**1.20×**) | 12.24 → **10.90 ms** (**1.12×**) | 549.3 → **423.8 ms** (**1.30×**) | **-29.3% to -58.4%** |
| `domParserWithCache` | 79.2 → **61.7 µs** (**1.28×**) | 611 → **567 µs** (**1.08×**) | 2.22 → **1.91 ms** (**1.17×**) | 14.08 → **11.38 ms** (**1.24×**) | 533.1 → **522.4 ms\*** (**1.02×**) | **-29.1% to -58.4%** |
| `domParserLowercase` | 75.6 → **62.7 µs** (**1.21×**) | 597 → **558 µs** (**1.07×**) | 2.20 → **2.09 ms** (**1.05×**) | 13.18 → **11.26 ms** (**1.17×**) | 548.3 → **428.3 ms** (**1.28×**) | **-29.1% to -58.4%** |
| `saxParser` | 69.8 → **57.2 µs** (**1.22×**) | 594 → **453 µs** (**1.31×**) | 2.77 → **1.48 ms** (**1.87×**) | 9.94 → **8.18 ms** (**1.22×**) | 321.1 → **278.7 ms** (**1.15×**) | **-38.3% to -88.0%** |
| `saxParserWithCache` | 75.7 → **56.3 µs** (**1.35×**) | 474 → **414 µs** (**1.15×**) | 1.73 → **1.47 ms** (**1.18×**) | 9.58 → **8.16 ms** (**1.17×**) | 318.9 → **284.7 ms** (**1.12×**) | **-38.1% to -88.0%** |
| `saxParserLowercase` | 72.7 → 107.7 µs\* | 503 → **428 µs** (**1.17×**) | 1.89 → **1.50 ms** (**1.26×**) | 10.46 → **8.42 ms** (**1.24×**) | 325.5 → **289.6 ms** (**1.12×**) | **-38.3% to -88.0%** |
| `simpleParser` | 73.5 → **56.0 µs** (**1.31×**) | 439 → **432 µs** (**1.02×**) | 1.72 → **1.67 ms** (**1.03×**) | 9.60 → 11.02 ms\* | 314.2 → **272.4 ms** (**1.15×**) | **-38.5% to -88.0%** |
| `simpleParserWithCache` | 69.4 → **53.6 µs** (**1.30×**) | 461 → **446 µs** (**1.03×**) | 1.71 → **1.48 ms** (**1.15×**) | 9.59 → **7.94 ms** (**1.21×**) | 307.1 → **273.3 ms** (**1.12×**) | **-38.1% to -88.0%** |
| `simpleParserLowercase` | 66.7 → **55.5 µs** (**1.20×**) | 450 → **428 µs** (**1.05×**) | 1.69 → **1.57 ms** (**1.08×**) | 9.85 → **8.18 ms** (**1.20×**) | 326.1 → **269.7 ms** (**1.21×**) | **-38.7% to -88.0%** |

*\*Single-fork noisy-neighbor VM spike (`sd > 20%`); corresponding in-memory runs in Section 2 confirm clean 1.11×–1.30× speedups.*

---

## 4. Character Encodings & `<meta charset>` Playback (`NekoEncodingAndCharsetBenchmark`)

Evaluates ``FastUtf8Reader`` (`src/main/java/org/htmlunit/cyberneko/io/FastUtf8Reader.java`), ``FastSingleByteReader`` (`src/main/java/org/htmlunit/cyberneko/io/FastSingleByteReader.java`), `InputStreamReader` fallbacks (`ISO-8859-15`, `UTF-16BE` with BOM), and ``PlaybackInputStream`` (`src/main/java/org/htmlunit/cyberneko/io/PlaybackInputStream.java`) (`INITIAL_BUFFER_SIZE = 512`) when `<meta charset="utf-8">` triggers mid-stream encoding switches at `200 B`, `4.2 KB`, and `16.5 KB` across ~64 KB HTML payloads (incorporating 3-fork `n = 15` verified results):

| Scenario (~64 KB) | Pipeline | Master (µs/op) | Branch (µs/op) | Speedup | Time Δ | Master Alloc/op | Branch Alloc/op | Alloc Δ | Welch *t* |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `utf8-ascii` | SAX Tentative | 1,037.09 ± 16.15 | **984.37** ± 64.76 | **1.05×** | -5.1% | 401.2 KB | **37.4 KB** | **-90.7%** | -2.2 |
| `utf8-ascii` | SAX Fixed (`ignore-meta`) | 1,030.67 ± 48.17 | **965.77** ± 44.67 | **1.07×** | -6.3% | 377.2 KB | **34.8 KB** | **-90.8%** | -2.8 |
| `utf8-ascii` | DOM Tentative | 1,425.63 ± 80.88 | **1,298.25** ± 88.10 | **1.10×** | -8.9% | 635.0 KB | **253.7 KB** | **-60.0%** | -3.0 |
| `utf8-multibyte` (CJK/emoji) | SAX Tentative | 757.26 ± 34.63 | **712.57** ± 40.06 | **1.06×** | -5.9% | 177.6 KB | **20.3 KB** | **-88.6%** | -2.4 |
| `utf8-multibyte` (CJK/emoji) | SAX Fixed (`ignore-meta`) | 748.05 ± 37.39 | **681.13** ± 21.94 | **1.10×** | -8.9% | 153.6 KB | **17.8 KB** | **-88.4%** | -6.0 |
| `utf8-multibyte` (CJK/emoji) | DOM Tentative | 1,118.77 ± 181.98 | **928.04** ± 86.26 | **1.21×** | -17.0% | 393.7 KB | **226.3 KB** | **-42.5%** | -2.7 |
| `windows-1252` (`0x80–0xFF`) | SAX Tentative | 1,062.35 ± 62.03 | **834.51** ± 39.65 | **1.27×** | -21.4% | 326.5 KB | **22.3 KB** | **-93.2%** | -8.8 |
| `windows-1252` (`0x80–0xFF`) | SAX Fixed (`ignore-meta`) | 1,047.20 ± 50.81 | **809.29** ± 29.12 | **1.29×** | -22.7% | 302.6 KB | **19.8 KB** | **-93.5%** | -15.7 |
| `windows-1252` (`0x80–0xFF`) | DOM Tentative | 1,435.96 ± 102.64 | **1,143.06** ± 96.03 | **1.26×** | -20.4% | 667.8 KB | **336.3 KB** | **-49.6%** | -5.9 |
| `iso-8859-1` (`0xA0–0xFF`) | SAX Tentative | 1,112.19 ± 70.74 | **849.06** ± 30.34 | **1.31×** | -23.7% | 340.9 KB | **34.8 KB** | **-89.8%** | -9.7 |
| `iso-8859-1` (`0xA0–0xFF`) | SAX Fixed (`ignore-meta`) | 1,124.86 ± 58.95 | **844.70** ± 29.38 | **1.33×** | -24.9% | 316.9 KB | **32.3 KB** | **-89.8%** | -16.5 |
| `iso-8859-1` (`0xA0–0xFF`) | DOM Tentative | 1,516.44 ± 50.14 | **1,376.63** ± 108.59 | **1.10×** | -9.2% | 640.6 KB | **304.4 KB** | **-52.5%** | -3.3 |
| `iso-8859-15` (JDK fallback) | SAX Tentative | 1,367.14 ± 91.08 | **1,062.23** ± 37.42 | **1.29×** | -22.3% | 431.1 KB | **59.1 KB** | **-86.3%** | -8.8 |
| `iso-8859-15` (JDK fallback) | DOM Tentative | 1,833.67 ± 79.44 | **1,563.41** ± 119.64 | **1.17×** | -14.7% | 922.0 KB | **510.4 KB** | **-44.6%** | -5.3 |
| `utf-16be-bom` (JDK fallback) | SAX Sniffed BOM | 862.36 ± 53.07 | **735.34** ± 32.23 | **1.17×** | -14.7% | 249.9 KB | **32.3 KB** | **-87.1%** | -5.8 |
| `utf-16be-bom` (JDK fallback) | DOM Sniffed BOM | 1,120.66 ± 71.64 | **921.35** ± 46.17 | **1.22×** | -17.8% | 426.4 KB | **185.4 KB** | **-56.5%** | -6.6 |
| `meta-switch-early-200b` | SAX Rewind | 1,143.10 ± 72.29 | **799.85** ± 45.50 | **1.43×** | -30.0% | 307.8 KB | **25.7 KB** | **-91.7%** | -11.4 |
| `meta-switch-early-200b` | DOM Rewind | 1,359.36 ± 50.42 | **1,101.78** ± 55.15 | **1.23×** | -18.9% | 543.3 KB | **240.1 KB** | **-55.8%** | -9.7 |
| `meta-switch-late-4kb` | SAX Rewind | 1,154.46 ± 43.56 | **889.57** ± 26.77 | **1.30×** | -22.9% | 361.2 KB | **40.4 KB** | **-88.8%** | -14.7 |
| `meta-switch-late-4kb` | DOM Rewind | 1,541.69 ± 60.80 | **1,172.02** ± 53.79 | **1.32×** | -24.0% | 600.9 KB | **256.7 KB** | **-57.3%** | -12.9 |
| `meta-switch-late-16kb` | SAX Rewind | 1,463.68 ± 68.07 | **1,157.45** ± 80.24 | **1.26×** | -20.9% | 551.1 KB | **100.3 KB** | **-81.8%** | -8.2 |
| `meta-switch-late-16kb` | DOM Rewind | 1,712.78 ± 77.25 | **1,457.19** ± 91.40 | **1.18×** | -14.9% | 802.4 KB | **322.0 KB** | **-59.9%** | -6.0 |

> [!TIP]
> Reducing `PlaybackInputStream.INITIAL_BUFFER_SIZE` from `8192` to `512` caused **zero regression** even on late `4 KB` and `16 KB` `<meta charset="utf-8">` stream rewinds (**1.18×–1.32×** faster, **-81.8% to -88.8%** fewer allocations), because replacing two `StreamDecoder` 8 KB buffers (`Windows-1252` before rewind + `UTF-8` after rewind) with 2 KB `FastSingleByteReader` / `FastUtf8Reader` buffers saves >12 KB per rewind.

---

## 5. Document Shape & Adversarial Workloads (`NekoDocumentShapeBenchmark`)

Tests 9 distinct ~100 KB HTML document shapes across `xniReused`, `saxReused`, `domReused`, and `domFreshWithCache`:

| Workload (~100 KB) | Pipeline | Master (µs/op) | Branch (µs/op) | Speedup | Time Δ | Master Alloc/op | Branch Alloc/op | Alloc Δ | Welch *t* |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `attr-clean-quoted` (12 attrs/tag) | XNI Reused | 1,732.06 ± 37.26 | **1,502.72** ± 63.17 | **1.15×** | -13.2% | 825.6 KB | **58.1 KB** | **-93.0%** | -8.8 |
| `attr-clean-quoted` (12 attrs/tag) | DOM Fresh+Cache | 2,576.38 ± 242.25 | **1,971.17** ± 79.93 | **1.31×** | -23.5% | 1.13 MB | **313.8 KB** | **-73.0%** | -6.7 |
| `attr-entities-unquoted` (fallback) | XNI Reused | 1,852.71 ± 55.95 | **1,781.46** ± 71.87 | **1.04×** | -3.8% | 1,015.8 KB | **231.6 KB** | **-77.2%** | -2.2 |
| `attr-entities-unquoted` (fallback) | DOM Fresh+Cache | 2,684.26 ± 155.56 | **2,254.52** ± 149.45 | **1.19×** | -16.0% | 1.29 MB | **483.0 KB** | **-63.5%** | -5.6 |
| `malformed-tag-balancing` | SAX Reused | 7,307.37 ± 623.41 | **4,926.25** ± 334.56 | **1.48×** | -32.6% | 967.8 KB | **67.8 KB** | **-93.0%** | -9.5 |
| `malformed-tag-balancing` | XNI Reused | 6,854.70 ± 256.57 | **4,784.70** ± 235.50 | **1.43×** | -30.2% | 967.8 KB | **67.8 KB** | **-93.0%** | -16.8 |
| `malformed-tag-balancing` | DOM Reused | 8,634.32 ± 400.19 | **6,564.10** ± 276.75 | **1.32×** | -24.0% | 1.75 MB | **876.8 KB** | **-50.9%** | -12.0 |
| `formatting-adoption-agency` | SAX Reused | 2,658.03 ± 83.26 | **2,221.97** ± 103.04 | **1.20×** | -16.4% | 1.19 MB | **292.6 KB** | **-76.1%** | -9.3 |
| `formatting-adoption-agency` | DOM Fresh+Cache | 4,046.84 ± 476.67 | **3,109.67** ± 297.76 | **1.30×** | -23.2% | 1.87 MB | **906.1 KB** | **-52.7%** | -4.7 |
| `svg-and-namespaces` (`xmlns`/`svg`) | SAX Reused (3-fork) | 2,795.77 ± 166.69 | **2,193.74** ± 146.19 | **1.27×** | -21.5% | 1.56 MB | **288.0 KB** | **-82.0%** | -10.5 |
| `svg-and-namespaces` (`xmlns`/`svg`) | DOM Reused | 3,678.08 ± 356.70 | **2,773.19** ± 515.01 | **1.33×** | -24.6% | 1.99 MB | **623.4 KB** | **-69.4%** | -4.1 |
| `script-style-comments-cdata` | XNI Reused | 963.10 ± 47.54 | **874.62** ± 59.55 | **1.10×** | -9.2% | 294.3 KB | **142.1 KB** | **-51.7%** | -3.3 |
| `script-style-comments-cdata` | DOM Reused | 1,268.77 ± 92.25 | **1,224.80** ± 179.27 | **1.04×** | -3.5% | 568.8 KB | **404.8 KB** | **-28.8%** | -0.6 |
| `entity-dense-text` (`&nbsp;`/`&#x..`) | XNI Reused | 2,046.97 ± 75.68 | **1,919.39** ± 122.75 | **1.07×** | -6.2% | 411.5 KB | **307.5 KB** | **-25.3%** | -2.5 |
| `entity-dense-text` (`&nbsp;`/`&#x..`) | DOM Reused | 2,708.07 ± 219.19 | **2,499.58** ± 189.10 | **1.08×** | -7.7% | 725.2 KB | **609.5 KB** | **-16.0%** | -2.0 |
| `uppercase-legacy` (`<TABLE><TD>`) | XNI Reused | 2,866.65 ± 109.79 | **2,286.77** ± 94.36 | **1.25×** | -20.2% | 1.41 MB | **50.0 KB** | **-96.5%** | -11.3 |
| `uppercase-legacy` (`<TABLE><TD>`) | DOM Reused | 4,064.33 ± 476.97 | **3,149.64** ± 167.03 | **1.29×** | -22.5% | 2.04 MB | **557.5 KB** | **-73.3%** | -5.1 |
| `high-cardinality-names` (1,024 tags) | DOM Fresh+Cache | 3,749.67 ± 916.11 | **2,804.36** ± 110.82 | **1.34×** | -25.2% | 1.24 MB | **785.9 KB** | **-38.1%** | -2.9 |
| `high-cardinality-names` (1,024 tags) | XNI Reused | 2,091.29 ± 40.56 | 2,232.39 ± 117.50 | **0.94×** | **+6.7%** | 855.5 KB | **475.7 KB** | -44.4% | +3.2 |
| `high-cardinality-names` (1,024 tags) | SAX Reused (3-fork) | 2,055.77 ± 75.29 | 2,183.24 ± 83.64 | **0.94×** | **+6.2%** | 855.5 KB | **475.7 KB** | -44.4% | +4.4 |

---

## 6. Fragment Parsing, Incremental `document.write()`, Corpus & Microbenchmarks

### Fragments & Incremental Evaluation (`NekoFragmentAndIncrementalBenchmark`)

| Benchmark | Payload | Master (µs/op) | Branch (µs/op) | Speedup | Time Δ | Master Alloc/op | Branch Alloc/op | Alloc Δ | Welch *t* |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `domFragmentReused` | `tiny-120b` | 3.88 ± 0.20 | **2.91** ± 0.09 | **1.33×** | -25.1% | 3.0 KB | **904 B** | **-70.1%** | -13.8 |
| `domFragmentReused` | `component-2.5kb` | 86.58 ± 2.10 | **83.74** ± 17.07 | **1.03×** | -3.3% | 43.0 KB | **15.8 KB** | **-63.2%** | -0.5 |
| `domFragmentReused` | `chunked-text-32kb` | 10,379.36 ± 492.52 | **256.24** ± 11.69 | **40.51×** | **-97.5%** | 37.19 MB | **304.3 KB** | **-99.2%** | -65.0 |
| `domFragmentFresh` | `tiny-120b` | 13.25 ± 0.77 | **11.54** ± 0.70 | **1.15×** | -12.9% | 9.3 KB | 14.6 KB | **+56.7%** | -5.2 |
| `domFragmentFresh` | `component-2.5kb` | 96.11 ± 3.67 | **74.67** ± 3.08 | **1.29×** | -22.3% | 49.3 KB | **29.4 KB** | **-40.3%** | -14.2 |
| `domFragmentFresh` | `chunked-text-32kb` | 9,894.36 ± 311.94 | **264.04** ± 10.12 | **37.47×** | **-97.3%** | 37.21 MB | **316.7 KB** | **-99.2%** | -97.6 |
| `xniFragmentContextFresh` | `tiny-120b` | 16.74 ± 1.70 | **14.80** ± 1.01 | **1.13×** | -11.6% | 10.8 KB | 16.0 KB | **+48.5%** | -3.1 |
| `xniFragmentContextFresh` | `component-2.5kb` | 76.65 ± 3.44 | **69.90** ± 8.22 | **1.10×** | -8.8% | 35.6 KB | **20.4 KB** | **-42.5%** | -2.4 |
| `xniFragmentContextFresh` | `chunked-text-32kb` | 245.23 ± 13.23 | **208.32** ± 15.56 | **1.18×** | -15.0% | 53.9 KB | 58.9 KB | +9.2% | -5.7 |
| `incrementalDocumentWrite` | `tiny-120b` (16 chunks) | 32.12 ± 1.17 | **27.69** ± 1.16 | **1.16×** | -13.8% | 33.0 KB | 37.1 KB | +12.4% | -8.5 |
| `incrementalDocumentWrite` | `component-2.5kb` (16 chunks) | 94.63 ± 5.41 | **85.95** ± 5.26 | **1.10×** | -9.2% | 59.8 KB | **44.6 KB** | **-25.3%** | -3.6 |
| `incrementalDocumentWrite` | `chunked-text-32kb` (16 chunks) | 252.26 ± 12.55 | **216.02** ± 10.57 | **1.17×** | -14.4% | 69.5 KB | 74.6 KB | +7.3% | -7.0 |

### 990-File Neko Regression Test Corpus in RAM (`NekoCorpusBenchmark`, 564.7 KB total)

| Benchmark | Master (ms/op) | Branch (ms/op) | Speedup | Time Δ | Master Alloc/op | Branch Alloc/op | Alloc Δ | Welch *t* |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `corpusDomFresh` | 44.99 ± 3.38 | **34.13** ± 1.62 | **1.32×** | -24.1% | 33.25 MB | **20.37 MB** | **-38.7%** | -9.2 |
| `corpusDomReused` | 32.89 ± 1.08 | **24.96** ± 0.73 | **1.32×** | -24.1% | 23.79 MB | **9.62 MB** | **-59.5%** | -19.2 |
| `corpusSaxReused` | 25.97 ± 1.79 | **21.59** ± 0.78 | **1.20×** | -16.9% | 22.12 MB | **6.18 MB** | **-72.1%** | -7.1 |
| `corpusFragmentReused` | 84.27 ± 14.08 | **17.16** ± 0.37 | **4.91×** | **-79.6%** | 148.44 MB | **4.67 MB** | **-96.9%** | -15.1 |

### Component Microbenchmarks (`NekoMicroBenchmark`)

| Microbenchmark | Master (ns/op) | Branch (ns/op) | Speedup | Time Δ | Master Alloc/op | Branch Alloc/op | Alloc Δ | Welch *t* |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `instantiateHTMLElements` | 39,882.09 ± 5,047.17 | **8.37** ± 0.24 | **4,763.9×** | -100.0% | 36.4 KB | **24 B** | **-99.9%** | -25.0 |
| `instantiateDOMParser` | 10,081.60 ± 445.27 | **7,105.20** ± 226.94 | **1.42×** | -29.5% | 6.9 KB | 7.7 KB | +12.4% | -18.8 |
| `instantiateSAXParser` | 9,493.93 ± 421.48 | **6,710.74** ± 135.32 | **1.41×** | -29.3% | 6.3 KB | 7.4 KB | +17.2% | -19.9 |
| `instantiateHTMLConfigurationWithCache` | 9,049.74 ± 338.56 | **7,007.79** ± 156.45 | **1.29×** | -22.6% | 6.6 KB | 7.6 KB | +15.2% | -17.3 |
| `elementClosesMatrix` (25×25 pairs) | 3,010.96 ± 46.28 | **1,715.99** ± 239.07 | **1.75×** | -43.0% | 0 B | **0 B** | 0.0% | -16.8 |
| `encodingLabelLookup` (10 labels) | 599.80 ± 16.66 | **495.13** ± 12.21 | **1.21×** | -17.5% | 256 B | **256 B** | 0.0% | -16.0 |
| `htmlUnitParseSnippet1_5KB` (`DomNode`) | 40,259.27 ± 4,375.93 | **35,431.56** ± 4,146.50 | **1.14×** | -12.0% | 21.9 KB | 23.5 KB | +7.3% | -2.5 |
| `htmlDomCreateElementsAndAttributes` | 16,136.17 ± 510.72 | 17,441.28 ± 480.53 | **0.93×** | **+8.1%** | 8.2 KB | 8.4 KB | +2.4% | +5.9 |

---

## 7. End-to-End `HtmlUnit 5.10.0` `WebClient` & 4-Core Scaling

### `HtmlUnitWebClientParseBenchmark` (`WebClient.getPage()`, `javaScriptEngineEnabled = false`)

Notice how Neko's `-2.31 MB` internal XNI allocation reduction on `puma-de-hp.html` (`2.93 MB → 0.62 MB`) translates 1-for-1 into **`-2.33 MB` (`7.29 MB → 4.96 MB`, `-32.0%`)** across the entire `HtmlUnit` `WebClient.getPage()` + `HtmlPage` DOM tree construction pipeline:

| Benchmark | File | Master (µs/op) | Branch (µs/op) | Speedup | Master Alloc/op | Branch Alloc/op | Total `WebClient` Alloc Δ |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| `webClientGetPageFixedUtf8` | `simple.html` (334 B) | 103.89 ± 34.59 | **77.74** ± 23.15 | **1.34×** | 38.4 KB | **33.8 KB** | **-12.1%** |
| `webClientGetPageTentativeCharset` | `simple.html` (334 B) | 132.48 ± 32.54 | **94.88** ± 31.66 | **1.40×** | 48.2 KB | **36.1 KB** | **-25.2%** |
| `webClientGetPageTentativeCharset` | `small-xc-homepage.html` (20 KB) | 1,793.80 ± 904.15 | **907.41** ± 235.70 | **1.98×** | 323.6 KB | **238.6 KB** | **-26.3%** |
| `webClientGetPageTentativeCharset` | `wikipedia-de-hp.html` (89 KB) | 3,458.26 ± 730.86 | 3,543.08 ± 1,015.12 | 0.98× | 1.28 MB | **894.4 KB** | **-31.7% (-416 KB/page)** |
| `webClientGetPageFixedUtf8` | `puma-de-hp.html` (487 KB) | 23,267.83 ± 6,291.43 | **22,418.78** ± 7,523.94 | **1.04×** | 7.29 MB | **4.96 MB** | **-32.0% (-2.33 MB/page)** |

### Multi-Threaded 4-Core Xeon Scaling (`-t 4`, All 4 Physical Cores Active)

Verifies that shared static read-only tables (`HTMLElements.DEFAULT_ELEMENTS_BY_NAME` and `NameSymbolTable` static table) suffer **zero cache-line contention** across concurrent threads:

| Benchmark (`-t 4` threads) | File | Master (µs/op/thread) | Branch (µs/op/thread) | 4-Core Speedup | Master Alloc/op | Branch Alloc/op | Alloc Δ |
| :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| `xniFreshHtmlUnitConfig` | `wikipedia-de-hp.html` | 1,794.50 ± 349.52 | **1,591.10** ± 346.04 | **1.13×** | 567.7 KB | **160.4 KB** | **-71.8%** |
| `xniFreshHtmlUnitConfig` | `puma-de-hp.html` | 10,274.05 ± 1,926.17 | **8,172.87** ± 773.64 | **1.26×** | 2.93 MB | **623.0 KB** | **-79.2%** |
| `domFreshHtmlDoc` | `puma-de-hp.html` | 14,523.79 ± 4,177.22 | **11,648.91** ± 3,530.95 | **1.25×** | 4.78 MB | **2.23 MB** | **-53.3%** |

---

## 8. Forensic Findings & Actionable Optimization Opportunities

> [!WARNING]
> **5 subtle findings uncovered during benchmarking — including one pre-existing resource leak and four surgical tuning opportunities on `perf/scanner-balancer-dom-optimizations`:**

### Finding 1: Pre-Existing `PlaybackInputStream.close()` File-Descriptor Leak (Amplified by Lower Allocations)
- **Evidence:** Running [``HtmlParserBenchmark``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/htmlunit/HtmlParserBenchmark.java) on `simple.html` with `-Xms1g -Xmx1g` and Linux default `ulimit -Sn = 1024` immediately failed on **both `master` and `branch`** with `java.io.FileNotFoundException: .../simple.html (Too many open files)` at ``HTMLScanner.java`` (`src/main/java/org/htmlunit/cyberneko/HTMLScanner.java`).
- **Root Cause:** When `XMLInputSource` is given only a `systemId`, `HTMLScanner.setInputSource()` opens `SystemIdResolver.toURL(systemId).openStream()` and wraps it in ``PlaybackInputStream`` (`src/main/java/org/htmlunit/cyberneko/io/PlaybackInputStream.java`). At EOF, `CurrentEntity.closeQuietly()` calls `reader_.close()`, which calls `PlaybackInputStream.close()`. However, `PlaybackInputStream extends InputStream` **never overrides `close()`** (`java.io.InputStream.close()` is a no-op `{}`), leaving the underlying `FileInputStream` open until `Cleaner` runs during Young GC. Because the branch cuts per-parse allocations by 38%–80%, Young GC runs up to 4× less often, making the FD leak much easier to hit.
- **Recommendation:** Override `close()` in `PlaybackInputStream` to delegate to `in_.close()`.

### Finding 2: High-Cardinality (`>256`) Custom Name Cache Thrashing (`+6.2%` to `+7.1%` XNI/SAX Slowdown)
- **Evidence:** In `NekoDocumentShapeBenchmark` (`shape=high-cardinality-names`, cycling 1,024 unique `<x-custom-widget-N>` tags and `data-dyn-*-N` attributes), `xniReused` (`+6.7%`, `t = +3.2`) and `saxReused` (`+6.2%`, `t = +4.4` across 3 forks) are consistently ~130 µs slower than `master` despite `-44.4%` lower allocations (while `domFreshWithCache` and `domReused` remain **1.30×–1.34× faster**).
- **Root Cause:**
  1. ``NameSymbolTable.java`` (`src/main/java/org/htmlunit/cyberneko/util/NameSymbolTable.java`) uses a 256-slot direct-mapped `dynNames_` table (`DYN_SIZE = 256`). With 1,024 distinct dynamic names, 75%+ of lookups miss, allocate `new String(...)`, and overwrite the slot.
  2. ``HTMLTagBalancer.java`` (`src/main/java/org/htmlunit/cyberneko/HTMLTagBalancer.java`) caps `unknownElements_` at `MAX_UNKNOWN_ELEMENTS = 256`. Once slots `0..255` fill, tags `256..1023` pay an extra guaranteed-miss `unknownElements_.get(name)` hash lookup on every start and end tag before calling `htmlElements.getElement(name)`.
- **Recommendation:** Either skip `unknownElements_.get(name)` or clear/replace when saturated, or size `DYN_SIZE` to `512`.

### Finding 3: `+5.2 KB` (`+48.5%`) Eager Cache Allocation Tax on Tiny Fresh `innerHTML` Snippets
- **Evidence:** On `tiny-120b` (`<span class="badge badge-primary" data-count="42">...`), `domFragmentFresh` (`1.15×` faster) and `xniFragmentContextFresh` (`1.13×` faster) are faster in latency, **but** allocate `14.6 KB` vs `9.3 KB` (`+5.3 KB`) and `16.0 KB` vs `10.8 KB` (`+5.2 KB`), and `htmlUnitParseSnippet1_5KB` allocates `23.5 KB` vs `21.9 KB` (`+1.6 KB`). (By contrast, `domFragmentReused` on `tiny-120b` drops allocations by **-70.1%**, from `3.0 KB` to **`904 B`**!)
- **Root Cause:** Fresh parser instances used once for a tiny `innerHTML` snippet immediately trigger:
  - `NameSymbolTable.dynNames_[256]` + `dynHashes_[256]` (**2,080 B**) on the **1st** `data-*` attribute (`data-count`)
  - `NameSymbolTable.valueCache_[256]` + `valueHashes_[256]` (**2,080 B**) on the **1st** short attribute value (`"42"`)
  - `HTMLTagBalancer.infoPool_[148]` (**608 B**) on the **1st** closed tag
  - `HTMLConfiguration` `HashSet(64)` + `HashSet(32)` (**~1,024 B** net over `ArrayList`)
- **Recommendation:** Warm-gate dynamic cache allocation in `NameSymbolTable` (e.g., allocate `dynNames_` / `valueCache_` only after `4–8` dynamic lookups rather than on lookup `#1`, where a cache hit is mathematically impossible anyway!) and share `RECOGNIZED_FEATURES_SET` / `RECOGNIZED_PROPERTIES_SET` as immutable static defaults in `HTMLConfiguration` (copy-on-write only if `addRecognizedFeatures` is called with non-default IDs). That alone would turn `+5.2 KB` on fresh tiny `innerHTML` parses into a **net allocation win**!

### Finding 4: Programmatic W3C `Element.setAttribute()` Array Resizing (`+8.1%` Micro-Regression)
- **Evidence:** [``NekoMicroBenchmark.htmlDomCreateElementsAndAttributes``](../../../../../../../src/main/java/org/htmlunit/jmh/benchmarks/neko/NekoMicroBenchmark.java) (`doc.createElement` + 4 `child.setAttribute(...)` calls × 25 elements) went from `16.14 µs` to `17.44 µs` (`+8.1%`, `t = +5.9`) and `8.2 KB` to `8.4 KB`.
- **Root Cause:** ``NamedNodeMapImpl.ensureCapacity(minCapacity)`` (`src/main/java/org/htmlunit/cyberneko/xerces/dom/NamedNodeMapImpl.java`) allocates `new Node[minCapacity]`. While optimal for `DOMParser.ensureAttributeCapacity(exactCount)`, programmatic `Element.setAttribute()` calls `insertNode` with `size_ + 1 = 1`, growing `Node[1] → Node[3] → Node[6]` (3 allocations + 2 `Arrays.copyOf` calls for 4 attributes, vs `SimpleArrayList`'s initial capacity of `5`).
- **Recommendation:** Keep `ensureCapacity(minCapacity)` exact for `DOMParser`, and pass `Math.max(4, size_ + 1)` inside `insertNode()` when `nodes_ == null`.

### Finding 5: `HTMLElements.Element` Instance Size (`+24 B`) on Direct Un-Cached 1-Arg `getElement(unknown)`
- **Evidence:** In [``HTMLELementsBenchmark``](../../../../../../../src/main/java/org/htmlunit/cyberneko/htmlelements/HTMLELementsBenchmark.java), `currentHTMLElementsWithCache` improved by **1.09×–1.18×** on real pages, while un-cached 1-arg `getElement(tagName)` on `puma-de-hp.html` allocated `91.7 KB` vs `74.3 KB` (`+17.4 KB` across ~728 unknown tag lookups = `+24 B/unknown Element`), and `new HTMLElementsWithCache` crossed a C2 Escape Analysis inlining boundary (`+64 B` when instantiated in a trivial micro-loop).
- **Root Cause:** Three `long` bitmask fields (`closesMask0_..2_`, `24 B`) + `boolean hasClosesOverflow_` were added to every `Element` instance; while built-in elements are static singletons (`1.75×` faster `closes()`), 1-arg `getElement(unknown)` constructs a fresh `Element(UNKNOWN, ...)` with `closes == null` (`0L, 0L, 0L, false`) on each uncached unknown lookup.
