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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.htmlunit.cyberneko.xerces.xni.Augmentations;
import org.htmlunit.cyberneko.xerces.xni.NamespaceContext;
import org.htmlunit.cyberneko.xerces.xni.QName;
import org.htmlunit.cyberneko.xerces.xni.XMLAttributes;
import org.htmlunit.cyberneko.xerces.xni.XMLDocumentHandler;
import org.htmlunit.cyberneko.xerces.xni.XMLLocator;
import org.htmlunit.cyberneko.xerces.xni.XMLString;
import org.htmlunit.cyberneko.xerces.xni.XNIException;
import org.htmlunit.cyberneko.xerces.xni.parser.XMLDocumentSource;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.ext.LexicalHandler;

/**
 * Shared low-overhead handlers, resource loaders, and deterministic HTML payload builders
 * for JMH benchmarks of {@code neko-htmlunit}.
 */
public final class NekoBenchmarkSupport {

    public static final String RESOURCE_DIR = "src/main/resources/org/htmlunit/jmh/benchmarks/htmlunit/";
    public static final String CLASSPATH_PREFIX = "/org/htmlunit/jmh/benchmarks/htmlunit/";

    private NekoBenchmarkSupport() {
    }

    public static byte[] loadResourceBytes(final String fileName) throws IOException {
        final Path fsPath = Path.of(RESOURCE_DIR + fileName);
        if (Files.isRegularFile(fsPath)) {
            return Files.readAllBytes(fsPath);
        }
        final Path directPath = Path.of(fileName);
        if (Files.isRegularFile(directPath)) {
            return Files.readAllBytes(directPath);
        }
        final String cpName = fileName.startsWith(RESOURCE_DIR)
                ? CLASSPATH_PREFIX + fileName.substring(RESOURCE_DIR.length())
                : CLASSPATH_PREFIX + fileName;
        try (InputStream in = NekoBenchmarkSupport.class.getResourceAsStream(cpName)) {
            if (in == null) {
                throw new IOException("Resource not found: " + fileName);
            }
            return in.readAllBytes();
        }
    }

    public static String loadResourceUtf8(final String fileName) throws IOException {
        return new String(loadResourceBytes(fileName), StandardCharsets.UTF_8);
    }

    /**
     * Lightweight XNI sink handler that touches element names, attribute counts/values,
     * character lengths, and comments to prevent dead-code elimination without per-event
     * {@code Blackhole} fence overhead.
     */
    public static final class SinkXniHandler implements XMLDocumentHandler {
        private XMLDocumentSource source_;
        private int sink_;

        public void resetSink() {
            sink_ = 1;
        }

        public int sink() {
            return sink_;
        }

        @Override
        public void startDocument(final XMLLocator locator, final String encoding,
                final NamespaceContext namespaceContext, final Augmentations augs) throws XNIException {
            if (encoding != null) {
                sink_ = sink_ * 31 + encoding.length();
            }
        }

        @Override
        public void xmlDecl(final String version, final String encoding,
                final String standalone, final Augmentations augs) throws XNIException {
        }

        @Override
        public void doctypeDecl(final String rootElement, final String publicId,
                final String systemId, final Augmentations augs) throws XNIException {
            if (rootElement != null) {
                sink_ = sink_ * 31 + rootElement.length();
            }
        }

        @Override
        public void comment(final XMLString text, final Augmentations augs) throws XNIException {
            sink_ = sink_ * 31 + text.length();
        }

        @Override
        public void processingInstruction(final String target, final XMLString data,
                final Augmentations augs) throws XNIException {
            if (data != null) {
                sink_ = sink_ * 31 + data.length();
            }
        }

        @Override
        public void startElement(final QName element, final XMLAttributes attributes,
                final Augmentations augs) throws XNIException {
            final String raw = element.getRawname();
            final int attrLen = attributes != null ? attributes.getLength() : 0;
            int h = (raw != null ? raw.length() : 0) + (attrLen << 4);
            if (attrLen > 0) {
                final String v0 = attributes.getValue(0);
                if (v0 != null) {
                    h += v0.length();
                }
            }
            if (augs != null) {
                h ^= 1;
            }
            sink_ = sink_ * 31 + h;
        }

        @Override
        public void emptyElement(final QName element, final XMLAttributes attributes,
                final Augmentations augs) throws XNIException {
            startElement(element, attributes, augs);
        }

        @Override
        public void characters(final XMLString text, final Augmentations augs) throws XNIException {
            sink_ = sink_ * 31 + text.length();
        }

        @Override
        public void endElement(final QName element, final Augmentations augs) throws XNIException {
            final String raw = element.getRawname();
            if (raw != null) {
                sink_ += raw.length();
            }
        }

        @Override
        public void startCDATA(final Augmentations augs) throws XNIException {
            sink_ ^= 7;
        }

        @Override
        public void endCDATA(final Augmentations augs) throws XNIException {
            sink_ ^= 13;
        }

        @Override
        public void endDocument(final Augmentations augs) throws XNIException {
        }

        @Override
        public void setDocumentSource(final XMLDocumentSource source) {
            source_ = source;
        }

        @Override
        public XMLDocumentSource getDocumentSource() {
            return source_;
        }
    }

    /**
     * Lightweight SAX sink handler implementing both {@link ContentHandler} and {@link LexicalHandler}.
     */
    public static final class SinkSaxHandler implements ContentHandler, LexicalHandler {
        private int sink_;

        public void resetSink() {
            sink_ = 1;
        }

        public int sink() {
            return sink_;
        }

        @Override
        public void setDocumentLocator(final Locator locator) {
        }

        @Override
        public void startDocument() throws SAXException {
            sink_ += 3;
        }

        @Override
        public void endDocument() throws SAXException {
        }

        @Override
        public void startPrefixMapping(final String prefix, final String uri) throws SAXException {
            if (uri != null) {
                sink_ += uri.length();
            }
        }

        @Override
        public void endPrefixMapping(final String prefix) throws SAXException {
        }

        @Override
        public void startElement(final String uri, final String localName,
                final String qName, final Attributes atts) throws SAXException {
            final int attrLen = atts != null ? atts.getLength() : 0;
            int h = (qName != null ? qName.length() : 0) + (attrLen << 4);
            if (attrLen > 0) {
                final String v0 = atts.getValue(0);
                if (v0 != null) {
                    h += v0.length();
                }
            }
            sink_ = sink_ * 31 + h;
        }

        @Override
        public void endElement(final String uri, final String localName, final String qName) throws SAXException {
            if (qName != null) {
                sink_ += qName.length();
            }
        }

        @Override
        public void characters(final char[] ch, final int start, final int length) throws SAXException {
            sink_ = sink_ * 31 + length;
        }

        @Override
        public void ignorableWhitespace(final char[] ch, final int start, final int length) throws SAXException {
            sink_ += length;
        }

        @Override
        public void processingInstruction(final String target, final String data) throws SAXException {
            if (data != null) {
                sink_ += data.length();
            }
        }

        @Override
        public void skippedEntity(final String name) throws SAXException {
        }

        @Override
        public void startDTD(final String name, final String publicId, final String systemId) throws SAXException {
            if (name != null) {
                sink_ += name.length();
            }
        }

        @Override
        public void endDTD() throws SAXException {
        }

        @Override
        public void startEntity(final String name) throws SAXException {
        }

        @Override
        public void endEntity(final String name) throws SAXException {
        }

        @Override
        public void startCDATA() throws SAXException {
            sink_ ^= 7;
        }

        @Override
        public void endCDATA() throws SAXException {
            sink_ ^= 13;
        }

        @Override
        public void comment(final char[] ch, final int start, final int length) throws SAXException {
            sink_ = sink_ * 31 + length;
        }
    }

    /**
     * Generates deterministic encoding benchmark payloads (~64 KB target size).
     */
    public static EncodingPayload buildEncodingPayload(final String scenario) throws IOException {
        final int targetBytes = 65_536;
        final StringBuilder sb = new StringBuilder(targetBytes + 4096);

        switch (scenario) {
            case "utf8-ascii": {
                sb.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>ASCII Benchmark</title></head><body>\n");
                int idx = 0;
                while (sb.length() < targetBytes) {
                    sb.append("<article class=\"card item-").append(idx & 31)
                      .append("\" id=\"post-").append(idx)
                      .append("\" data-kind=\"news\"><header><h2>Performance Engineering Article ")
                      .append(idx)
                      .append("</h2></header><p>Careful microbenchmarking requires controlling warmup, fork isolation, ")
                      .append("allocation profiling, and input representation.</p><footer><a href=\"/posts/")
                      .append(idx).append("\">Read more</a></footer></article>\n");
                    idx++;
                }
                sb.append("</body></html>");
                return new EncodingPayload(sb.toString().getBytes(StandardCharsets.UTF_8), "UTF-8", true);
            }
            case "utf8-multibyte": {
                sb.append("<!DOCTYPE html><html lang=\"mul\"><head><meta charset=\"utf-8\"><title>Multibyte UTF-8</title></head><body>\n");
                int idx = 0;
                while (sb.toString().getBytes(StandardCharsets.UTF_8).length < targetBytes) {
                    sb.append("<section class=\"intl-block\" data-index=\"").append(idx).append("\">")
                      .append("<h3>Übersicht &amp; Präzision für München, Zürich, Österreich — 東京・日本語テキスト解析ベンチマーク</h3>")
                      .append("<p>Emoji surrogates across buffer boundaries: 🚀🔥🧪📊⚡🎯🌍✨ café naïve résumé Ελληνικά Кириллица ")
                      .append("高速なHTMLパーサーの最適化テスト ").append(idx).append("</p></section>\n");
                    idx++;
                }
                sb.append("</body></html>");
                return new EncodingPayload(sb.toString().getBytes(StandardCharsets.UTF_8), "UTF-8", true);
            }
            case "windows-1252": {
                final Charset cp1252 = Charset.forName("windows-1252");
                sb.append("<!DOCTYPE html><html lang=\"de\"><head><meta charset=\"windows-1252\"><title>CP1252</title></head><body>\n");
                int idx = 0;
                while (sb.length() < targetBytes) {
                    sb.append("<div class=\"price-box\" data-row=\"").append(idx).append("\">")
                      .append("<span class=\"title\">\u201EQualit\u00E4tspr\u00FCfung\u201C \u2013 Gro\u00DFz\u00FCgige Rabatte \u2022 ")
                      .append("149,95 \u20AC inkl. MwSt. \u2122</span>")
                      .append("<p>Franz\u00F6sisch \u0153uvre, Spanisch Ma\u00F1ana, Skandinavisch \u00C5ngstr\u00F6m \u2014 Eintrag ")
                      .append(idx).append("</p></div>\n");
                    idx++;
                }
                sb.append("</body></html>");
                return new EncodingPayload(sb.toString().getBytes(cp1252), "windows-1252", true);
            }
            case "iso-8859-1": {
                sb.append("<!DOCTYPE html><html lang=\"fr\"><head><meta charset=\"iso-8859-1\"><title>Latin1</title></head><body>\n");
                int idx = 0;
                while (sb.length() < targetBytes) {
                    sb.append("<div class=\"entry\" id=\"e").append(idx).append("\">")
                      .append("<p>R\u00E9sum\u00E9 d\u00E9taill\u00E9\u00A0: \u00AB\u00A0\u00C9valuation compl\u00E8te de l\u0027\u00E9dition ")
                      .append(idx).append(" \u00E0 Z\u00FCrich &amp; Gen\u00E8ve (\u00A9 2026 \u00B1 1\u00B0)\u00A0\u00BB</p></div>\n");
                    idx++;
                }
                sb.append("</body></html>");
                return new EncodingPayload(sb.toString().getBytes(StandardCharsets.ISO_8859_1), "ISO-8859-1", true);
            }
            case "iso-8859-15": {
                final Charset latin9 = Charset.forName("ISO-8859-15");
                sb.append("<!DOCTYPE html><html lang=\"de\"><head><meta charset=\"iso-8859-15\"><title>Latin9</title></head><body>\n");
                int idx = 0;
                while (sb.length() < targetBytes) {
                    sb.append("<div class=\"offer\" id=\"o").append(idx).append("\">")
                      .append("<p>Sonderangebot f\u00FCr 99 \u20AC in M\u00FCnchen &amp; Stra\u00DFburg (c\u0153ur) #")
                      .append(idx).append("</p></div>\n");
                    idx++;
                }
                sb.append("</body></html>");
                return new EncodingPayload(sb.toString().getBytes(latin9), "ISO-8859-15", true);
            }
            case "utf-16be-bom": {
                sb.append("<!DOCTYPE html><html lang=\"de\"><head><title>UTF16 BOM</title></head><body>\n");
                int idx = 0;
                while (sb.length() * 2 < targetBytes) {
                    sb.append("<div class=\"row\" data-id=\"").append(idx)
                      .append("\"><p>UTF-16BE mit BOM Erkennung f\u00FCr Einträge #").append(idx).append("</p></div>\n");
                    idx++;
                }
                sb.append("</body></html>");
                final ByteArrayOutputStream baos = new ByteArrayOutputStream(targetBytes + 2048);
                baos.write(0xFE);
                baos.write(0xFF);
                baos.write(sb.toString().getBytes(StandardCharsets.UTF_16BE));
                return new EncodingPayload(baos.toByteArray(), null, false);
            }
            case "meta-switch-early-200b":
                return buildMetaSwitchPayload(120, targetBytes);
            case "meta-switch-late-4kb":
                return buildMetaSwitchPayload(4_200, targetBytes);
            case "meta-switch-late-16kb":
                return buildMetaSwitchPayload(16_500, targetBytes);
            default:
                throw new IllegalArgumentException("Unknown encoding scenario: " + scenario);
        }
    }

    private static EncodingPayload buildMetaSwitchPayload(final int headPrefixBytes, final int totalTargetBytes) {
        final StringBuilder sb = new StringBuilder(totalTargetBytes + 4096);
        sb.append("<!DOCTYPE html>\n<html lang=\"de\">\n<head>\n");
        int linkIdx = 0;
        while (sb.length() < headPrefixBytes) {
            sb.append("<link rel=\"preload\" href=\"/assets/chunk-").append(linkIdx++)
              .append(".js\" as=\"script\" crossorigin=\"anonymous\">\n");
        }
        sb.append("<meta charset=\"utf-8\">\n<title>Late Meta Charset Switch</title>\n</head>\n<body>\n");
        int row = 0;
        while (sb.toString().getBytes(StandardCharsets.UTF_8).length < totalTargetBytes) {
            sb.append("<div class=\"item\" data-row=\"").append(row)
              .append("\"><h2>Pr\u00E4zise Zeichenkodierungsumschaltung #").append(row)
              .append("</h2><p>Gro\u00DFe Kopfzeilen vor dem Meta-Charset-Tag erzwingen PlaybackInputStream-Pufferwachstum und Rewind.</p></div>\n");
            row++;
        }
        sb.append("</body></html>");
        // encoding = null forces default Windows-1252 first, then <meta charset="utf-8"> triggers playback & switch
        return new EncodingPayload(sb.toString().getBytes(StandardCharsets.UTF_8), null, false);
    }

    public record EncodingPayload(byte[] bytes, String declaredEncoding, boolean fixedCharset) {
    }

    /**
     * Generates deterministic ~100 KB HTML documents stressing distinct parser subsystems and edge cases.
     */
    public static byte[] buildDocumentShapePayload(final String shape) {
        final int targetSize = 100_000;
        final StringBuilder sb = new StringBuilder(targetSize + 8192);

        switch (shape) {
            case "attr-clean-quoted": {
                sb.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>Attr Heavy</title></head><body>\n");
                int i = 0;
                while (sb.length() < targetSize) {
                    sb.append("<div id=\"card-").append(i)
                      .append("\" class=\"flex items-center justify-between px-4 py-3 bg-white border rounded-lg shadow-sm\"")
                      .append(" data-testid=\"product-card\" data-variant=\"primary\" data-state=\"active\"")
                      .append(" data-index=\"").append(i & 15).append("\" role=\"region\" tabindex=\"0\"")
                      .append(" aria-expanded=\"false\" aria-live=\"polite\" dir=\"ltr\" lang=\"en\">")
                      .append("<button type='button' class='btn btn-sm' data-action='buy' disabled='disabled'>Buy</button>")
                      .append("</div>\n");
                    i++;
                }
                sb.append("</body></html>");
                break;
            }
            case "attr-entities-unquoted": {
                sb.append("<!DOCTYPE html><html><head><meta charset=utf-8><title>Attr Fallback</title></head><body>\n");
                int i = 0;
                while (sb.length() < targetSize) {
                    sb.append("<a href = \"/search?q=rock&amp;roll&amp;page=").append(i)
                      .append("&amp;lang=de&#x26;sort=asc\" title = 'Tom &amp; Jerry &#8212; Episode ")
                      .append(i).append("' data-raw=unquoted_value_").append(i & 31)
                      .append(" data-flag disabled itemscope data- spaced = \"  padded   value  \">Item ")
                      .append(i).append("</a>\n");
                    i++;
                }
                sb.append("</body></html>");
                break;
            }
            case "high-cardinality-names": {
                sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>High Cardinality</title></head><body>\n");
                int i = 0;
                while (sb.length() < targetSize) {
                    final int tagId = i % 1024;
                    final int a1 = (i * 3) % 1024;
                    final int a2 = (i * 7 + 1) % 1024;
                    final int a3 = (i * 11 + 2) % 1024;
                    sb.append("<x-custom-widget-").append(tagId)
                      .append(" data-dyn-prop-").append(a1).append("=\"val").append(i & 63).append('"')
                      .append(" data-dyn-attr-").append(a2).append("=\"uniq-").append(i).append('"')
                      .append(" aria-custom-").append(a3).append("=\"true\">")
                      .append("<span>Content ").append(i).append("</span>")
                      .append("</x-custom-widget-").append(tagId).append(">\n");
                    i++;
                }
                sb.append("</body></html>");
                break;
            }
            case "malformed-tag-balancing": {
                sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Malformed</title><body>\n");
                int i = 0;
                while (sb.length() < targetSize) {
                    sb.append("<div class=\"wrap\"><p>Unclosed paragraph ").append(i)
                      .append("<div>Block inside p<ul><li>First item<li>Second item<p>Nested unclosed p")
                      .append("<table><tr><td>Cell 1<td>Cell 2<tr><td>Row 2 Cell 1</span></p></table>")
                      .append("<select><option>Opt 1<option>Opt 2</select></div>\n");
                    i++;
                }
                break;
            }
            case "formatting-adoption-agency": {
                sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Formatting Stack</title></head><body>\n");
                int i = 0;
                while (sb.length() < targetSize) {
                    sb.append("<div class=\"rte\"><b class=\"bold\"><i class=\"italic\"><a href=\"/link/")
                      .append(i).append("\" class=\"anchor\">Link start ")
                      .append("<div class=\"block-in-a\">Block inside anchor ").append(i)
                      .append("</a> still italic </b><span>after bold</span></div>")
                      .append("<p><font color=\"red\" size=\"3\">Unclosed font across paragraphs</p><p>Reopened font ")
                      .append(i).append("</font></p></div>\n");
                    i++;
                }
                sb.append("</body></html>");
                break;
            }
            case "svg-and-namespaces": {
                sb.append("<!DOCTYPE html><html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"en\"><head><meta charset=\"utf-8\"/></head><body>\n");
                int i = 0;
                while (sb.length() < targetSize) {
                    sb.append("<div class=\"icon-holder\" xml:lang=\"en\">")
                      .append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" ")
                      .append("viewBox=\"0 0 24 24\" width=\"24\" height=\"24\" aria-hidden=\"true\">")
                      .append("<defs><linearGradient id=\"grad-").append(i).append("\" gradientUnits=\"userSpaceOnUse\">")
                      .append("<stop offset=\"0%\" stop-color=\"#ff0\"/><stop offset=\"100%\" stop-color=\"#f00\"/>")
                      .append("</linearGradient><clipPath id=\"clip-").append(i).append("\"><rect width=\"24\" height=\"24\"/></clipPath></defs>")
                      .append("<g clip-path=\"url(#clip-").append(i).append(")\"><use xlink:href=\"#icon-base\"/>")
                      .append("<path d=\"M12 2L2 7l10 5 10-5-10-5zM2 17l10 5 10-5\" fill=\"url(#grad-").append(i).append(")\"/></g>")
                      .append("</svg></div>\n");
                    i++;
                }
                sb.append("</body></html>");
                break;
            }
            case "script-style-comments-cdata": {
                sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n");
                for (int s = 0; s < 120; s++) {
                    sb.append(".component-").append(s)
                      .append(" > .child:not([disabled]) { display: flex; margin: 4px 8px; color: #1a2b3c; content: 'a > b'; }\n");
                }
                sb.append("</style></head><body>\n");
                int i = 0;
                while (sb.length() < targetSize) {
                    sb.append("<!-- Component block comment ").append(i)
                      .append(" with -- dashes and <div class=\"ignored\">tags</div> inside -->\n")
                      .append("<script type=\"text/javascript\">/*<![CDATA[*/\n")
                      .append("function runWidget").append(i).append("(a,b){for(var k=0;k<a.length;k++){if(a[k]<b&&a[k]!==--b){")
                      .append("window.__sink=(window.__sink||0)+a[k];}}return '<span>not-end-script</span>';}\n")
                      .append("/*]]>*/</script>\n<div id=\"slot-").append(i).append("\">Ready</div>\n");
                    i++;
                }
                sb.append("</body></html>");
                break;
            }
            case "entity-dense-text": {
                sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Entities</title></head><body>\n");
                int i = 0;
                while (sb.length() < targetSize) {
                    sb.append("<p class=\"prose\">AT&amp;T &mdash; Q").append((i & 3) + 1)
                      .append("&nbsp;Report: &ldquo;Revenue &ge; &#8364;1,250&nbsp;M &plusmn; 2.5%&rdquo; ")
                      .append("(&copy;&nbsp;2026, &#x1F4C8; &rarr; &alpha;/&beta; &lt; 0.05 &amp; bare & ampersand #")
                      .append(i).append(")</p>\n");
                    i++;
                }
                sb.append("</body></html>");
                break;
            }
            case "uppercase-legacy": {
                sb.append("<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 4.01 Transitional//EN\">")
                  .append("<HTML><HEAD><META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">")
                  .append("<TITLE>LEGACY ENTERPRISE TABLE</TITLE></HEAD><BODY BGCOLOR=\"#FFFFFF\">\n<TABLE BORDER=\"1\" CELLPADDING=\"4\">");
                int i = 0;
                while (sb.length() < targetSize) {
                    sb.append("<TR CLASS=\"ROW-EVEN\" VALIGN=\"TOP\">")
                      .append("<TD WIDTH=\"120\" ALIGN=\"RIGHT\"><FONT FACE=\"Arial\" SIZE=\"2\"><B>ID-").append(i).append("</B></FONT></TD>")
                      .append("<TD WIDTH=\"300\" ALIGN=\"LEFT\"><A HREF=\"/DETAIL.ASP?ID=").append(i).append("\">RECORD ITEM ").append(i).append("</A></TD>")
                      .append("<TD WIDTH=\"80\" ALIGN=\"CENTER\"><INPUT TYPE=\"CHECKBOX\" NAME=\"SEL\" VALUE=\"").append(i).append("\" CHECKED></TD>")
                      .append("</TR>\n");
                    i++;
                }
                sb.append("</TABLE></BODY></HTML>");
                break;
            }
            default:
                throw new IllegalArgumentException("Unknown shape: " + shape);
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }
}
