/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.report.io.viewsheet.html;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.report.Hyperlink;
import inetsoft.report.StyleConstants;
import inetsoft.report.StyleFont;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.internal.Common;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The HTML export writes a rich title and its footnote as positioned HTML: every box and text
 * at its resolved place, the text as written, one sentence for assistive technology. The markup
 * tests use hand-built titles, so they do not depend on the machine's fonts; the export tests
 * compare the page with the title the export resolved.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class HTMLRichTitleTest {
   @BeforeEach
   void setUp() {
      savedSvgSupport = SVGSupport._CACHE[0];
      // core has no batik: an SVG support that only gives plain graphics
      SVGSupport svg = mock(SVGSupport.class);
      when(svg.createSVGGraphics()).thenAnswer(
         inv -> new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics());
      SVGSupport._CACHE[0] = svg;
      logger = (Logger) LoggerFactory.getLogger(AbstractVSExporter.class);
      log = new ListAppender<>();
      log.start();
      logger.addAppender(log);
   }

   @AfterEach
   void tearDown() {
      logger.detachAppender(log);
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   // ---- geometry and run kinds ----

   @Test
   void theTitleSitsInItsContentBox() {
      ResolvedRichTitle rich = title(cell(0, 0, 100, 20));
      rich.setOffsetY(7);

      Element root = render(rich);

      assertBox(root, 10.5, 20, 300, 60);
      assertEquals("absolute", style(root).get("position"));
      assertEquals("hidden", style(root).get("overflow"), "the lane clips");
      assertEquals("5", style(root).get("z-index"));
      assertEquals(1, root.children().size());
      assertBox(root.child(0), 0, 7, 300, rich.getContentHeight());
   }

   @Test
   void aCellClipsAndDrawsItsBoxBehindItsLines() {
      ResolvedCell cell = cell(12, 3, 100, 20, line(4, 5, 90, 14, text("Revenue", 0, 0)));
      cell.setBackgroundColor(new Color(0x112233));
      cell.setRadius(6);
      cell.setBox(1, 2, 95, 17);

      Element root = render(title(cell));

      Element box = root.child(0).child(0);
      assertBox(box, 12, 3, 100, 20);
      assertEquals("hidden", style(box).get("overflow"), "the cell clips what runs past it");
      assertEquals(2, box.children().size(), "the box, then the line");
      assertBox(box.child(0), 1, 2, 95, 17);
      assertEquals("#112233", style(box.child(0)).get("background"));
      assertEquals("6px", style(box.child(0)).get("border-radius"));
      assertBox(box.child(1), 4, 5, 90, 14);
   }

   @Test
   void aCellWithoutABackgroundHasNoBox() {
      Element root = render(title(cell(0, 0, 100, 20, line(0, 0, 90, 14, text("a", 0, 0)))));

      assertEquals(1, root.child(0).child(0).children().size(), "the line only");
   }

   @Test
   void aTextRunNeverWrapsAndSitsOnItsBaseline() {
      ResolvedRun run = new ResolvedRun("Net  revenue ", new Font("Roboto", Font.BOLD, 15),
                                        new Color(0x0a0b0c), 7, 2, 80, 18, 14);

      Element svg = onlyLine(render(titleOf(run))).child(0);

      assertTextAt(svg, "Net  revenue ", run.getAwtFont(), 7, 2, 18);
      assertEquals("visible", style(svg).get("overflow"), "a taller font is not cut");
      Element text = svg.child(0);
      Map<String, String> style = style(text);
      assertEquals("bold 15px Roboto, roboto, arial, helvetica, sans-serif", style.get("font"));
      assertEquals("#0a0b0c", style.get("fill"));
      assertNull(style.get("text-decoration"));
      assertEquals("14", text.attr("y"), "the baseline is the ascent");
   }

   // a reader without the font gets a wider one, which must not run past the cell or a pill
   @Test
   void everyTextIsFittedToItsWidthInTheLayout() {
      String text = "West 20,307";
      ResolvedRun badge = ResolvedRun.badge(
         text, FONT, Color.RED, 0, 0, 90, 18, 11,
         new ResolvedBadge(Color.PINK, 9, 4, 1, 13, null));
      ResolvedRun key = ResolvedRun.key(
         FONT, Color.BLACK, 0, 0, 200, 18, 12,
         List.of(new ResolvedKeyEntry(text, 14, 0, 3, 10, 9, (KeySwatch) null)), text, 120);
      ResolvedFootnote note = new ResolvedFootnote(
         List.of(new ResolvedFootnote.Line(List.of(
            new ResolvedFootnote.Run(text, FONT, Color.BLACK, 0)))), 16, 12f, 280, text);
      double width = Common.stringWidth(text, FONT);

      Element line = onlyLine(render(titleOf(text(text, 0, 0), badge, key)));
      List<Element> texts = new ArrayList<>(line.getElementsContainingOwnText(text));
      texts.addAll(parse(HTMLRichTitle.footnote(note, "note", BOUNDS, 5, null))
                      .getElementsContainingOwnText(text));

      assertEquals(5, texts.size(), "the run, the badge, a label, the rest and the note");

      for(Element element : texts) {
         assertFalse(element.attr("textLength").isEmpty(), element.outerHtml());
         assertEquals(width, Double.parseDouble(element.attr("textLength")), 0.001);
         assertEquals("spacingAndGlyphs", element.attr("lengthAdjust"));
      }
   }

   @Test
   void aTextWithoutWidthIsNotFitted() {
      Element svg = onlyLine(render(titleOf(text("\u200B", 0, 0)))).child(0);

      // zero would hide the text in some browsers
      assertNotEquals("0", svg.child(0).attr("textLength"));
      assertEquals("\u200B", svg.wholeText());
   }

   @Test
   void everyTextTakesTheDirectionOfItsFirstLetter() {
      String text = "\u05E9\u05DC\u05D5\u05DD 12 Rev";
      ResolvedRun badge = ResolvedRun.badge(
         text, FONT, Color.RED, 0, 0, 90, 18, 11,
         new ResolvedBadge(Color.PINK, 9, 4, 1, 13, null));
      ResolvedRun key = ResolvedRun.key(
         FONT, Color.BLACK, 0, 0, 200, 18, 12,
         List.of(new ResolvedKeyEntry(text, 14, 0, 3, 10, 9, (KeySwatch) null)), text, 120);
      ResolvedFootnote note = new ResolvedFootnote(
         List.of(new ResolvedFootnote.Line(List.of(
            new ResolvedFootnote.Run(text, FONT, Color.BLACK, 0)))), 16, 12f, 280, text);

      Element line = onlyLine(render(titleOf(text(text, 0, 0), badge, key)));
      List<Element> spans = new ArrayList<>(line.getElementsContainingOwnText(text));
      spans.addAll(parse(HTMLRichTitle.footnote(note, "note", BOUNDS, 5, null))
                      .getElementsContainingOwnText(text));

      assertEquals(5, spans.size(), "the run, the badge, a label, the rest and the note");

      for(Element span : spans) {
         assertEquals("plaintext", style(span).get("unicode-bidi"), span.outerHtml());
         assertEquals(text, span.wholeText(), "in the order it is read");
      }
   }

   @Test
   void aTextRunKeepsItsLines() {
      ResolvedRun both = new ResolvedRun(
         "x", new StyleFont("Roboto", Font.PLAIN | StyleFont.UNDERLINE | StyleFont.STRIKETHROUGH,
                            12, StyleConstants.THIN_LINE, StyleConstants.THIN_LINE),
         Color.BLACK, 0, 0, 10, 10, 8);
      ResolvedRun under = new ResolvedRun(
         "x", new StyleFont("Roboto", Font.PLAIN | StyleFont.UNDERLINE, 12,
                            StyleConstants.THIN_LINE), Color.BLACK, 20, 0, 10, 10, 8);

      Element line = onlyLine(render(titleOf(both, under)));

      assertEquals("underline line-through", style(line.child(0).child(0)).get("text-decoration"));
      assertEquals("underline", style(line.child(1).child(0)).get("text-decoration"));
   }

   @Test
   void aSymbolIsItsPathInItsBox() {
      ResolvedRun run = ResolvedRun.symbol(SymbolShape.UP, FONT, new Color(0x00aa11), 3, 4, 9);

      Element svg = onlyLine(render(titleOf(run))).child(0);

      assertEquals("svg", svg.tagName());
      assertBox(svg, 3, 4, 9, 9);
      assertEquals("0 0 10 10", svg.attr("viewBox"));
      assertEquals(SymbolShape.UP.svgPath(), svg.child(0).attr("d"));
      assertEquals("#00aa11", svg.child(0).attr("fill"));
   }

   @Test
   void aBadgeIsAPillWithItsSymbolAndText() {
      ResolvedRun symbol = ResolvedRun.symbol(SymbolShape.DOWN, FONT, Color.RED, 6, 4, 8);
      ResolvedRun run = ResolvedRun.badge(
         "12%", FONT, new Color(0x991b1b), 30, 1, 50, 18, 11,
         new ResolvedBadge(new Color(0xfee2e2), 9, 17, 3, 13, symbol));

      Element pill = onlyLine(render(titleOf(run))).child(0);

      assertBox(pill, 30, 1, 50, 18);
      assertEquals("#fee2e2", style(pill).get("background"));
      assertEquals("9px", style(pill).get("border-radius"));
      assertEquals("svg", pill.child(0).tagName());
      assertBox(pill.child(0), 6, 4, 8, 8);
      Map<String, String> text = style(pill.child(1));
      assertEquals(List.of("17px", "3px", "13px", "#991b1b"),
                   List.of(text.get("left"), text.get("top"), text.get("height"),
                           style(pill.child(1).child(0)).get("fill")));
      assertEquals("11", pill.child(1).child(0).attr("y"));
      assertEquals("12%", pill.wholeText());
   }

   @Test
   void aBadgeWithoutAFillHasNoPillColour() {
      ResolvedRun run = ResolvedRun.badge("New", FONT, Color.BLACK, 0, 0, 40, 16, 11,
                                          new ResolvedBadge(null, 8, 5, 2, 13, null));

      Element pill = onlyLine(render(titleOf(run))).child(0);

      assertNull(style(pill).get("background"));
      assertEquals(1, pill.children().size(), "the text only");
      assertFalse(pill.outerHtml().contains("null"), pill.outerHtml());
   }

   @Test
   void aKeyDrawsItsSwatchesLabelsAndRest() {
      String svg = "<svg xmlns='http://www.w3.org/2000/svg'><text>\u00e9</text></svg>";
      ResolvedRun run = ResolvedRun.key(
         FONT, new Color(0x333333), 5, 2, 200, 32, 12,
         List.of(new ResolvedKeyEntry("East", 14, 1, 3, 10, 9, new StubSwatch(svg)),
                 new ResolvedKeyEntry("West", 15, 0, 19, 10, 9, 16, new StubSwatch(svg))),
         "+2 more", 60, 16, 2);

      Element line = onlyLine(render(titleOf(run)));

      assertEquals(List.of("img", "svg", "img", "svg", "svg"),
                   line.children().stream().map(Element::tagName).toList());
      assertBox(line.child(0), 6, 5, 10, 9);
      assertBox(line.child(2), 5, 21, 10, 9);
      assertEquals("", line.child(0).attr("alt"));
      String src = line.child(0).attr("src");
      assertTrue(src.startsWith("data:image/svg+xml;base64,"), src);
      assertEquals(svg, new String(Base64.getDecoder().decode(src.substring(src.indexOf(',') + 1)),
                                   StandardCharsets.UTF_8));
      assertTextAt(line.child(1), "East", FONT, 19, 2, 32);
      assertTextAt(line.child(3), "West", FONT, 20, 18, 16);
      assertTextAt(line.child(4), "+2 more", FONT, 65, 18, 16);
      assertEquals("#333333", style(line.child(4).child(0)).get("fill"));
   }

   @Test
   void aKeyLineSettledInItsRoomIsDrawnThere() {
      ResolvedRun run = ResolvedRun.key(
         FONT, Color.BLACK, 5, 2, 200, 32, 12,
         List.of(new ResolvedKeyEntry("East", 14, 1, 11, 10, 9, 8, new StubSwatch("<svg/>"))),
         null, 0, 0, 2);

      Element line = onlyLine(render(titleOf(run)));

      assertBox(line.child(0), 6, 13, 10, 9);
      assertTextAt(line.child(1), "East", FONT, 19, 10, 24);
   }

   @Test
   void aSwatchWithoutSvgIsAPng() throws Exception {
      ResolvedRun run = ResolvedRun.key(
         FONT, Color.BLACK, 0, 0, 100, 16, 12,
         List.of(new ResolvedKeyEntry("East", 14, 0, 3, 10, 8, new StubSwatch(null))), null, 0);

      Element line = onlyLine(render(titleOf(run)));

      String src = line.child(0).attr("src");
      assertTrue(src.startsWith("data:image/png;base64,"), src);
      BufferedImage img = ImageIO.read(new ByteArrayInputStream(
         Base64.getDecoder().decode(src.substring(src.indexOf(',') + 1))));
      assertEquals(new Dimension(20, 16), new Dimension(img.getWidth(), img.getHeight()));
      assertEquals(StubSwatch.INK.getRGB(), img.getRGB(19, 15), "the swatch fills its box");
      assertBox(line.child(0), 0, 3, 10, 8);
      assertEquals(2, line.children().size(), "no rest text");
   }

   @Test
   void anEntryWithoutASwatchIsItsLabel() {
      ResolvedRun run = ResolvedRun.key(
         FONT, Color.BLACK, 0, 0, 100, 16, 12,
         List.of(new ResolvedKeyEntry("East", 14, 0, 3, 10, 8, null)), null, 0);

      Element line = onlyLine(render(titleOf(run)));

      assertEquals(0, line.select("img").size());
      assertEquals("East", line.wholeText());
   }

   @Test
   void aBarIsItsTrackWithTheFillFromTheLeft() {
      ResolvedRun run = ResolvedRun.progress(FONT, new Color(0x2563eb), 8, 5, 100, 6,
                                             new Color(0xe5e7eb), 72);

      Element track = onlyLine(render(titleOf(run))).child(0);

      assertBox(track, 8, 5, 100, 6);
      assertEquals("#e5e7eb", style(track).get("background"));
      assertEquals("3px", style(track).get("border-radius"));
      assertEquals("hidden", style(track).get("overflow"));
      assertEquals(1, track.children().size());
      assertBox(track.child(0), 0, 0, 72, 6);
      assertEquals("#2563eb", style(track.child(0)).get("background"));
      assertEquals("3px", style(track.child(0)).get("border-radius"));
   }

   @Test
   void aNarrowFillIsRoundAndAnEmptyBarHasNone() {
      Element line = onlyLine(render(titleOf(
         ResolvedRun.progress(FONT, Color.BLUE, 0, 0, 100, 7, Color.GRAY, 3),
         ResolvedRun.progress(FONT, Color.BLUE, 0, 10, 100, 7, null, 0))));

      assertEquals("1.5px", style(line.child(0).child(0)).get("border-radius"));
      assertEquals(0, line.child(1).children().size(), "no fill at zero");
      assertNull(style(line.child(1)).get("background"), "no track colour");
   }

   // ---- hostile content ----

   @ParameterizedTest
   @ValueSource(strings = {
      "a<b & c>d \"q\" 'p'", "</span></div><script>alert(1)</script>",
      "</style><img src=x onerror=alert(1)>", "&lt;b&gt; &amp;",
      "\u4e2d\u6587 \u05e9\u05dc\u05d5\u05dd \u0645\u0631\u062d\u0628\u0627 \u0416 \ud83d\ude00", "before\u0001after"
   })
   void textReachesThePageAsWritten(String text) {
      ResolvedRun badge = ResolvedRun.badge(text, FONT, Color.BLACK, 0, 0, 40, 16, 11,
                                            new ResolvedBadge(Color.WHITE, 8, 5, 2, 13, null));
      ResolvedRun key = ResolvedRun.key(
         FONT, Color.BLACK, 0, 0, 100, 16, 12,
         List.of(new ResolvedKeyEntry(text, 14, 0, 3, 10, 8, null)), text, 50);

      Element root = render(titleOf(text(text, 0, 0), badge, key), text);

      Element line = onlyLine(root);
      assertEquals(3 + 1, line.children().size(), "a text, a badge, a label and the rest");
      line.children().forEach(child -> assertEquals(text, child.wholeText()));
      assertEquals(text, root.attr("aria-label"));
      assertEquals(0, root.select("script, img, style").size());
   }

   @Test
   void aLineBreakOrTabInAValueIsASpace() {
      Element line = onlyLine(render(titleOf(text("a\nb\r\nc\rd\u2028e\tf", 0, 0))));

      assertEquals("a b c d e f", line.wholeText());
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "x';color:red;background:url(http://evil)", "a\"><script>alert(1)</script>", "f(g", "a\\",
      "x;}</style>{", "3 of 9 Barcode", "a\u0001b\nc", "[x"
   })
   void aFontNameCannotLeaveItsDeclaration(String name) {
      ResolvedRun run = new ResolvedRun("text", new Font(name, Font.PLAIN, 14), Color.BLACK, 1, 2,
                                        30, 16, 12);

      Element root = render(titleOf(run));

      Element text = onlyLine(root).child(0).child(0);
      assertEquals(0, root.select("script").size());
      String style = text.attr("style");
      assertTrue(style.matches(
         "white-space:pre;unicode-bidi:plaintext;font:14px " +
         "(\"[^\"\\\\;{}<>\\p{Cntrl}]+\"|a|abc), roboto, arial, helvetica, sans-serif;" +
         "fill:#000000"), style);
   }

   @Test
   void idAndSentenceAreEscaped() {
      Element root = parse(HTMLRichTitle.title(titleOf(text("x", 0, 0)), "richTitle_a'b<c", BOUNDS,
                                               null, 5, "It's <b>\"up\"</b> & more"));

      assertEquals("richTitle_a'b<c", root.id());
      assertEquals("It's <b>\"up\"</b> & more", root.attr("aria-label"));
   }

   // ---- assistive technology ----

   @Test
   void theSentenceIsReadOnceForTheWholeTitle() {
      Element root = render(titleOf(text("Revenue", 0, 0)), "Revenue is up.");

      assertEquals("img", root.attr("role"), "its content is not read");
      assertEquals("Revenue is up.", root.attr("aria-label"));
      assertEquals("Revenue", root.wholeText(), "the sentence is not in the page's text");
      assertEquals(1, root.ownerDocument().select("[role], [aria-label], [title]").size());
   }

   @Test
   void withoutASentenceTheTextIsRead() {
      Element root = render(titleOf(text("Revenue", 0, 0)), (String) null);

      assertFalse(root.hasAttr("role"));
      assertFalse(root.hasAttr("aria-label"));
   }

   // ---- link ----

   @Test
   void aWebLinkCoversTheWholeTitle() {
      Element root = render(titleOf(text("x", 0, 0)),
                            new Hyperlink.Ref("http://host/p?a=1&b=it's", Hyperlink.WEB_LINK));

      String script = root.attr("onclick");
      assertTrue(script.endsWith("window.open(\"http://host/p?a=1&b=it's\")"), script);
      assertTrue(script.startsWith("if(!window.getSelection().toString())"), script);
      assertEquals("pointer", style(root).get("cursor"));
      assertEquals(1, root.ownerDocument().select("[onclick]").size());
   }

   @Test
   void aLinkCannotLeaveItsString() {
      Element root = render(titleOf(text("x", 0, 0)), new Hyperlink.Ref(
         "http://h/\");alert(1);(\"\\\n'><script>alert(2)</script>", Hyperlink.WEB_LINK));

      String script = root.attr("onclick");
      String literal = script.substring(script.indexOf("open(\"") + 6, script.length() - 2);
      assertFalse(literal.contains("\""), script);
      assertFalse(literal.contains("\n"), script);
      assertTrue(literal.contains("\\x22);alert(1);(\\x22\\\\"), script);
      assertTrue(script.endsWith("\")"), script);
      assertEquals(0, root.ownerDocument().select("script").size());
   }

   @Test
   void otherLinksAreNotWritten() {
      for(Hyperlink.Ref ref : Arrays.asList(
         null, new Hyperlink.Ref("1^128^__NULL__^vs", Hyperlink.VIEWSHEET_LINK)))
      {
         Element root = render(titleOf(text("x", 0, 0)), ref);

         assertFalse(root.hasAttr("onclick"));
         assertNull(style(root).get("cursor"));
      }
   }

   // ---- footnote ----

   @Test
   void theFootnoteIsPositionedText() {
      Font bold = new Font("Roboto", Font.BOLD, 11);
      Font plain = new Font("Roboto", Font.PLAIN, 11);
      Color ink = new Color(0x6b7280);
      ResolvedFootnote note = new ResolvedFootnote(
         List.of(new ResolvedFootnote.Line(List.of(
                    new ResolvedFootnote.Run("Net: ", bold, ink, 0),
                    new ResolvedFootnote.Run("a<b & c", plain, ink, 26.5f))),
                 new ResolvedFootnote.Line(List.of(
                    new ResolvedFootnote.Run("line two", plain, ink, 0)))),
         14, 10.25f, 280, "Net: a<b & c line two");

      Element root = parse(HTMLRichTitle.footnote(note, "richTitleFootnote_Chart1", BOUNDS, 6,
                                                  note.getText()));

      assertEquals("richTitleFootnote_Chart1", root.id());
      assertBox(root, 10.5, 20, 300, 60);
      assertEquals("hidden", style(root).get("overflow"));
      assertEquals("6", style(root).get("z-index"));
      assertEquals("img", root.attr("role"));
      assertEquals(note.getText(), root.attr("aria-label"));
      assertEquals(3, root.children().size());
      assertTextAt(root.child(0), "Net: ", bold, 0, 0, 14);
      assertTextAt(root.child(1), "a<b & c", plain, 26.5, 0, 14);
      assertTextAt(root.child(2), "line two", plain, 0, 14, 14);
      assertTrue(style(root.child(0).child(0)).get("font").startsWith("bold 11px Roboto"));
      assertEquals("rgba(107,114,128,1.0)", style(root.child(1).child(0)).get("fill"));
      assertEquals("10.25", root.child(1).child(0).attr("y"));
   }

   // ---- a title outside a chart ----

   @Test
   void theMarkupNeedsNothingOfAChart() {
      for(Method method : HTMLRichTitle.class.getDeclaredMethods()) {
         assertTrue(Stream.of(method.getParameterTypes()).map(Class::getName)
                       .noneMatch(n -> n.contains("Chart") || n.contains("VSAssembly") ||
                          n.contains("Exporter")), method.toString());
      }
   }

   // ---- the export ----

   @ParameterizedTest
   @EnumSource(value = VizMark.class, names = { "MODERN_LIGHT", "MODERN_DARK" })
   void anExportWritesTheTitleItResolved(VizMark mark) throws Exception {
      ChartVSAssemblyInfo info = titledChart(mark);
      info.setTitlePadding(new Insets(4, 8, 6, 10), CompositeValue.Type.CSS);
      info.setTitleLinkValue(new Hyperlink("http://host/page", Hyperlink.WEB_LINK));
      info.setRichTitle(boardTitle());
      info.getRichTitle().setAltTextValue("Quota is at <72%>.");
      ChartExporter exporter = new ChartExporter();

      Document page = export(exporter);

      Element root = page.getElementById("richTitle_" + CHART);
      assertNotNull(root, "the title is written");
      assertEquals("div", root.tagName());
      assertEquals(0, page.select("img").size(), "nothing is an image");
      assertEquals("Quota is at <72%>.", root.attr("aria-label"));
      assertTrue(root.attr("onclick").contains("window.open(\"http://host/page"),
                 root.attr("onclick"));
      assertEquals(exporter.info.getZIndex() + 1, Integer.parseInt(style(root).get("z-index")),
                   "above the title box");
      Insets in = exporter.insets;
      assertTrue(in.left >= 8 && in.top >= 4, "precondition: the title padding: " + in);
      assertBox(root, exporter.box.getX() + in.left, exporter.box.getY() + in.top,
                exporter.box.getWidth() - in.left - in.right,
                exporter.box.getHeight() - in.top - in.bottom);
      assertRunsMatch(exporter.rich, root);

      Color fill = ProgressRun.defaultFill(mark == VizMark.MODERN_DARK);
      Element bar = root.select("span[style*=overflow]").first();
      assertNotNull(bar, "the bar is written");
      assertEquals(hex(fill), style(bar.child(0)).get("background"));
      assertEquals(hex(Tone.MUTED.fill(mark == VizMark.MODERN_DARK)),
                   style(bar).get("background"));
   }

   @Test
   void anExportWritesTheFootnoteOnlyWhenItIsOn() throws Exception {
      ChartVSAssemblyInfo info = titledChart(VizMark.MODERN_LIGHT);
      RichTitle title = boardTitle();
      SymbolRun symbol = new SymbolRun("i1", SymbolShape.INFO);
      symbol.setTooltipValue("Share of the <yearly> quota.");
      title.getCells().get(0).getRuns().add(symbol);
      info.setRichTitle(title);

      Document off = export(new ChartExporter());
      title.setInfoFootnote(true);
      ChartExporter exporter = new ChartExporter();
      Document on = export(exporter);

      assertNull(off.getElementById("richTitleFootnote_" + CHART));
      Element root = on.getElementById("richTitleFootnote_" + CHART);
      assertNotNull(root, "the footnote is written");
      assertEquals("div", root.tagName());
      assertEquals(0, on.select("img").size());
      assertEquals(exporter.footnote.getText(), root.attr("aria-label"));
      assertTrue(root.wholeText().contains("Share of the <yearly> quota."), root.wholeText());
      assertBox(root, exporter.noteBox.getX(), exporter.noteBox.getY(),
                exporter.footnote.getWidth(), exporter.footnote.getHeight());
   }

   @Test
   void severalTitlesOnAPageHaveTheirOwnIds() {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      HTMLVSExporter exporter = new HTMLVSExporter(out);
      Viewsheet vs = new Viewsheet();

      for(String name : List.of("Chart1", "Chart2", "Embedded1.Chart1")) {
         ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
         info.setName(name);
         TextVSAssembly box = new TextVSAssembly();
         box.getVSAssemblyInfo().setPixelSize(new Dimension(300, 60));
         box.setViewsheet(vs);
         exporter.prepareAssembly(box);
         ResolvedFootnote note = new ResolvedFootnote(List.of(), 14, 10, 300, "note");
         exporter.drawRichTitle(info, box, titleOf(text(name, 0, 0)), new Insets(0, 0, 0, 0),
                                name);
         exporter.drawFootnote(info, box, note, "note");
      }

      Document page = close(exporter, out);

      List<String> ids = page.select("[id]").eachAttr("id");
      assertEquals(List.of("richTitle_Chart1", "richTitleFootnote_Chart1", "richTitle_Chart2",
                           "richTitleFootnote_Chart2", "richTitle_Embedded1.Chart1",
                           "richTitleFootnote_Embedded1.Chart1"), ids);
      assertEquals("Chart2", page.getElementById("richTitle_Chart2").wholeText());
   }

   @Test
   void aTitleThatFailsHalfWayWritesNothingAndTheExportGoesOn() throws Exception {
      ChartVSAssemblyInfo info = titledChart(VizMark.MODERN_LIGHT);
      RichTitle title = boardTitle();
      SymbolRun symbol = new SymbolRun("i1", SymbolShape.INFO);
      symbol.setTooltipValue("About it.");
      title.getCells().get(0).getRuns().add(symbol);
      title.setInfoFootnote(true);
      info.setRichTitle(title);
      ChartExporter exporter = new ChartExporter();
      // the first cell is fine, the second cell's text has no font
      exporter.replacement = title(
         cell(0, 0, 100, 20, line(0, 0, 100, 20, text("drawn first", 0, 0))),
         cell(0, 20, 100, 20, line(0, 0, 100, 20, new ResolvedRun(
            "poison", null, Color.BLACK, 0, 0, 40, 16, 12))));

      Document page = export(exporter);

      assertNull(page.getElementById("richTitle_" + CHART));
      assertFalse(page.outerHtml().contains("drawn first"), page.outerHtml());
      assertNotNull(page.getElementById("richTitleFootnote_" + CHART), "the export goes on");
      assertEquals(1, log.list.stream().filter(e -> e.getLevel() == Level.ERROR).count(),
                   "one log entry: " + log.list);
      assertTrue(exporter.source.endsWith("</body>"), "the page is complete");
   }

   @Test
   void aFootnoteThatFailsHalfWayWritesNothingAndTheTitleStays() throws Exception {
      ChartVSAssemblyInfo info = titledChart(VizMark.MODERN_LIGHT);
      RichTitle title = boardTitle();
      SymbolRun symbol = new SymbolRun("i1", SymbolShape.INFO);
      symbol.setTooltipValue("About it.");
      title.getCells().get(0).getRuns().add(symbol);
      title.setInfoFootnote(true);
      info.setRichTitle(title);
      ChartExporter exporter = new ChartExporter();
      // the first line is fine, the second has no font
      exporter.noteReplacement = new ResolvedFootnote(
         List.of(new ResolvedFootnote.Line(List.of(
                    new ResolvedFootnote.Run("drawn first", FONT, Color.BLACK, 0))),
                 new ResolvedFootnote.Line(List.of(
                    new ResolvedFootnote.Run("poison", null, Color.BLACK, 0)))),
         14, 10f, 280, "drawn first poison");

      Document page = export(exporter);

      assertNotNull(exporter.footnote, "precondition: a footnote is drawn");
      assertNull(page.getElementById("richTitleFootnote_" + CHART));
      assertFalse(exporter.source.contains("drawn first"), exporter.source);
      assertRunsMatch(exporter.rich, page.getElementById("richTitle_" + CHART));
      assertEquals(1, log.list.stream().filter(e -> e.getLevel() == Level.ERROR).count(),
                   "one log entry: " + log.list);
      assertTrue(exporter.source.endsWith("</body>"), "the page is complete");
      assertEquals(exporter.source.split("<div", -1).length,
                   exporter.source.split("</div>", -1).length, "every box is closed");
   }

   @Test
   void aChartWithoutARichTitleWritesNoneOfIt() throws Exception {
      ChartVSAssemblyInfo info = titledChart(VizMark.MODERN_LIGHT);
      ChartExporter modern = new ChartExporter();
      Document plain = export(modern);
      // a classic chart keeps its one-line text
      info.setVizMark(null);
      info.setRichTitle(boardTitle());
      ChartExporter classic = new ChartExporter();
      Document unmarked = export(classic);

      for(ChartExporter exporter : List.of(modern, classic)) {
         assertNull(exporter.rich, "no rich title is drawn");
         assertNull(exporter.footnote, "no footnote is drawn");
         assertFalse(exporter.source.contains("richTitle"), exporter.source);
      }

      assertTrue(plain.wholeText().contains("Chart"), plain.wholeText());
      assertTrue(unmarked.wholeText().contains("Quota attainment"), unmarked.wholeText());
   }

   @Test
   void otherImagesAreWrittenAsBefore() throws Exception {
      StringWriter out = new StringWriter();

      new HTMLCoordinateHelper().writeImage(
         new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), out, "Image1", BOUNDS,
         new Hyperlink.Ref("http://host/page", Hyperlink.WEB_LINK), null, false, "50", 3);

      assertEquals("<img id='Image1' style='z-index:3;position:absolute;left:10.5px;top:20.0px;" +
                   "width:300.0px;height:60.0px;opacity:0.5text-decoration:underline' " +
                   "onclick='window.open(\"http://host/page\");' src='data:image/png;base64,",
                   out.toString().replaceFirst("(base64,).*", "$1"));
   }

   // the page's text runs, badges and bars at the places the resolved title gives them
   private static void assertRunsMatch(ResolvedRichTitle rich, Element root) {
      Element content = root.child(0);
      assertBox(content, 0, rich.getOffsetY(), rich.getWidth(), rich.getContentHeight());
      assertEquals(rich.getCells().size(), content.children().size());

      for(int i = 0; i < rich.getCells().size(); i++) {
         ResolvedCell cell = rich.getCells().get(i);
         Element cellDiv = content.child(i);
         assertBox(cellDiv, cell.getX(), cell.getY(), cell.getWidth(), cell.getHeight());
         int skip = cell.getBackground() == null ? 0 : 1;
         assertEquals(cell.getLines().size() + skip, cellDiv.children().size());

         for(int j = 0; j < cell.getLines().size(); j++) {
            ResolvedLine line = cell.getLines().get(j);
            Element lineDiv = cellDiv.child(j + skip);
            assertBox(lineDiv, line.getX(), line.getTop(), line.getWidth(), line.getHeight());
            assertEquals(line.getRuns().size(), lineDiv.children().size());

            for(int k = 0; k < line.getRuns().size(); k++) {
               ResolvedRun run = line.getRuns().get(k);
               Element element = lineDiv.child(k);

               if(run.getKind() == null) {
                  assertTextAt(element, run.getText(), run.getAwtFont(), run.getX(), run.getTop(),
                               run.getHeight());
                  assertEquals(run.getColor(), style(element.child(0)).get("fill"));
               }
               else {
                  assertBox(element, run.getX(), run.getTop(), run.getWidth(), run.getHeight());
               }
            }
         }
      }
   }

   private static void assertTextAt(Element svg, String text, Font font, double x, double top,
                                    double height)
   {
      Map<String, String> style = style(svg);
      assertEquals("svg", svg.tagName());
      assertEquals(text, svg.wholeText());
      assertEquals(Common.stringWidth(text, font), px(style.get("width")), 0.001,
                   "width of " + text);
      assertEquals(x, px(style.get("left")), "left of " + text);
      assertEquals(top, px(style.get("top")), "top of " + text);
      assertEquals(height, px(style.get("height")), "height of " + text);
      assertEquals("pre", style(svg.child(0)).get("white-space"));
   }

   private static void assertBox(Element element, double x, double y, double width,
                                 double height)
   {
      Map<String, String> style = style(element);
      assertEquals("absolute", style.get("position"));
      assertEquals(List.of(x, y, width, height),
                   Stream.of("left", "top", "width", "height").map(n -> px(style.get(n)))
                      .toList(), element.attr("style"));
   }

   private static double px(String length) {
      assertNotNull(length);
      assertTrue(length.endsWith("px"), length);
      return Double.parseDouble(length.substring(0, length.length() - 2));
   }

   private static Map<String, String> style(Element element) {
      Map<String, String> style = new HashMap<>();

      for(String declaration : element.attr("style").split(";")) {
         int colon = declaration.indexOf(':');
         assertTrue(colon > 0, "a declaration: " + element.attr("style"));
         assertNull(style.put(declaration.substring(0, colon), declaration.substring(colon + 1)),
                    "declared once: " + declaration);
      }

      return style;
   }

   private static String hex(Color color) {
      return String.format("#%06x", color.getRGB() & 0xFFFFFF);
   }

   private static Element render(ResolvedRichTitle rich) {
      return render(rich, (String) null);
   }

   private static Element render(ResolvedRichTitle rich, String alt) {
      return parse(HTMLRichTitle.title(rich, "richTitle_Chart1", BOUNDS, null, 5, alt));
   }

   private static Element render(ResolvedRichTitle rich, Hyperlink.Ref ref) {
      return parse(HTMLRichTitle.title(rich, "richTitle_Chart1", BOUNDS, ref, 5, "alt"));
   }

   private static Element parse(String html) {
      Document page = Jsoup.parse("<body>" + html + "</body>");
      assertEquals(1, page.body().children().size(), "one element: " + html);
      assertEquals("", page.body().ownText(), "no text outside it: " + html);
      return page.body().child(0);
   }

   private static Element onlyLine(Element root) {
      return root.child(0).child(0).child(0);
   }

   private static ResolvedRun text(String text, int x, int top) {
      return new ResolvedRun(text, FONT, Color.BLACK, x, top, 40, 16, 12);
   }

   private static ResolvedLine line(int x, int top, int width, int height,
                                    ResolvedRun... runs)
   {
      return new ResolvedLine(x, top, width, height, 12, List.of(runs));
   }

   private static ResolvedCell cell(int x, int y, int width, int height, ResolvedLine... lines) {
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, x, y, width, height);
      cell.getLines().addAll(List.of(lines));
      return cell;
   }

   private static ResolvedRichTitle title(ResolvedCell... cells) {
      ResolvedRichTitle rich = new ResolvedRichTitle(300, new int[] { 300 }, new int[] { 40 },
                                                     List.of(cells));
      rich.setLaneHeight(60);
      return rich;
   }

   private static ResolvedRichTitle titleOf(ResolvedRun... runs) {
      return title(cell(0, 0, 300, 40, line(0, 0, 300, 20, runs)));
   }

   // "Quota attainment", then "72%", a bar and "Target $3.2M"
   private static RichTitle boardTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell top = new TitleCell(0, 0);
      top.getRuns().add(new TextRun("r1", "Quota attainment"));
      TitleCell bottom = new TitleCell(1, 0);
      bottom.getRuns().add(new TextRun("r2", "72%"));
      bottom.getRuns().add(new ProgressRun("r3", "72", "100"));
      bottom.getRuns().add(new TextRun("r4", "Target $3.2M"));
      title.getCells().add(top);
      title.getCells().add(bottom);
      return title;
   }

   private ChartVSAssemblyInfo titledChart(VizMark mark) {
      ChartVSAssembly chart = (ChartVSAssembly) getBox().getViewsheet().getAssembly(CHART);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      // the fixture's chart hides its title
      info.setTitleVisibleValue(true);
      info.setVizMark(mark);
      info.setPixelSize(new Dimension(500, 300));
      return info;
   }

   private ViewsheetSandbox getBox() {
      return viewsheetResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private Document export(ChartExporter exporter) throws Exception {
      exporter.export(getBox(), "Current View", 0, null);
      Document page = close(exporter, exporter.out);
      exporter.source = exporter.out.toString(StandardCharsets.UTF_8);
      return page;
   }

   private static Document close(HTMLVSExporter exporter, ByteArrayOutputStream out) {
      try {
         exporter.write();
      }
      catch(IOException ex) {
         throw new UncheckedIOException(ex);
      }

      return Jsoup.parse(out.toString(StandardCharsets.UTF_8));
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(true);
      return event;
   }

   /**
    * Exports only the chart, its body not painted, and keeps what the title is drawn from.
    */
   private static final class ChartExporter extends HTMLVSExporter {
      ChartExporter() {
         this(new ByteArrayOutputStream());
      }

      private ChartExporter(ByteArrayOutputStream out) {
         super(out);
         this.out = out;
      }

      @Override
      protected boolean needExport(VSAssembly assembly) {
         return super.needExport(assembly) && assembly != null &&
            CHART.equals(assembly.getAbsoluteName());
      }

      @Override
      protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph, DataSet data,
                                boolean imgOnly)
      {
      }

      @Override
      protected void writeSliceChart(ChartVSAssembly assembly, DataSet data, VGraphPair pair,
                                     boolean match, boolean imgOnly)
      {
      }

      @Override
      protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                   ResolvedRichTitle rich, Insets insets, String alt)
      {
         this.info = (ChartVSAssemblyInfo) info;
         this.rich = rich;
         this.insets = insets;
         this.box = getTitleImageBounds(coordinates(box), box, new Insets(0, 0, 0, 0));
         super.drawRichTitle(info, box, replacement == null ? rich : replacement, insets, alt);
      }

      @Override
      protected void drawFootnote(ChartVSAssemblyInfo info, TextVSAssembly box,
                                  ResolvedFootnote footnote, String alt)
      {
         this.footnote = footnote;
         noteBox = getTitleImageBounds(coordinates(box), box, new Insets(0, 0, 0, 0));
         super.drawFootnote(info, box, noteReplacement == null ? footnote : noteReplacement, alt);
      }

      private static HTMLCoordinateHelper coordinates(TextVSAssembly box) {
         HTMLCoordinateHelper helper = new HTMLCoordinateHelper();
         helper.setViewsheet(box.getViewsheet());
         return helper;
      }

      private final ByteArrayOutputStream out;
      private String source;
      private ResolvedRichTitle replacement;
      private ChartVSAssemblyInfo info;
      private ResolvedRichTitle rich;
      private Insets insets;
      private Rectangle2D box;
      private ResolvedFootnote footnote;
      private ResolvedFootnote noteReplacement;
      private Rectangle2D noteBox;
   }

   // fills its box; as SVG it is the given text
   private record StubSwatch(String document) implements KeySwatch {
      @Override
      public int width(int height) {
         return 10;
      }

      @Override
      public void paint(Graphics2D g, int x, int y, int height) {
         g.setColor(INK);
         g.fillRect(x, y, 10, height);
      }

      @Override
      public String svg(int height) {
         return document;
      }

      private static final Color INK = new Color(0x3366cc);
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private SVGSupport savedSvgSupport;
   private Logger logger;
   private ListAppender<ILoggingEvent> log;

   private static final String CHART = "Chart1";
   private static final Font FONT = new Font("Roboto", Font.PLAIN, 12);
   private static final Rectangle2D BOUNDS = new Rectangle2D.Double(10.5, 20, 300, 60);
}
