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
package inetsoft.report.io.viewsheet.ppt;

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.io.viewsheet.KpiCardExportFixture;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.util.CancelledException;
import org.apache.poi.xslf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openxmlformats.schemas.presentationml.x2006.main.CTGroupShape;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A KPI card on a slide: one group of shapes and editable texts, each part in its place. The card is
 * 220 by 100 at (43, 67), which is no whole number of points, with a padding of 12 and, in light, a
 * border of 1; the numbers follow from that, at 0.75 points per pixel.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardPptTest {
   @Test
   void aLightCardIsOneGroupOfShapesAndTexts() throws Exception {
      card(VizMark.MODERN_LIGHT, striped(Side.values()));
      List<XSLFShape> slide = slide();
      assertEquals(1, slide.size(), "one thing to move");
      XSLFGroupShape group = (XSLFGroupShape) slide.get(0);

      assertBox(43, 67, 220, 100, group.getAnchor());
      List<XSLFFreeformShape> forms = forms(group);
      assertPart(forms.get(0), Color.WHITE, 0, 0, 220, 100);
      assertPart(forms.get(1), ACCENT, 1, 1, 218, 98);
      assertBox(43, 67, 220, 100, forms.get(2).getAnchor());
      assertTrue(group.getShapes().stream().noneMatch(XSLFPictureShape.class::isInstance));
      // the third line's baseline is below the 66 px of the content
      assertEquals(List.of("New MRR", "$41,200"),
                   texts(group).stream().map(XSLFTextShape::getText).toList());

      // border 1, stripe 4, padding 12
      XSLFTextShape label = texts(group).get(0);
      assertEquals((43 + 17) * 0.75, label.getAnchor().getX(), 0.01);
      assertEquals(9, label.getTextParagraphs().get(0).getTextRuns().get(0).getFontSize(), 0.01);
      assertEquals(18, texts(group).get(1).getTextParagraphs().get(0).getTextRuns().get(0)
         .getFontSize(), 0.01);
   }

   // one side each, as all four would hide a mixed-up one
   @ParameterizedTest
   @CsvSource({ "TOP,1,1,218,4", "LEFT,1,1,4,98", "BOTTOM,1,95,218,4", "RIGHT,215,1,4,98" })
   void aStripeIsOnItsSide(Side side, int x, int y, int width, int height) throws Exception {
      TextVSAssembly card = card(VizMark.MODERN_LIGHT, striped(side));
      card.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setRoundCornerValue(0);
      XSLFGroupShape group = (XSLFGroupShape) slide().get(0);

      assertPart(forms(group).get(1), ACCENT, x, y, width, height);
      assertEquals((43 + 13 + (side == Side.LEFT ? 4 : 0)) * 0.75,
                   texts(group).get(0).getAnchor().getX(), 0.01);
   }

   // the look's fill is flattened over the page: AAAAAA at 38/255 over 1C1B1F and over 003366
   @ParameterizedTest
   @CsvSource({ "#1C1B1F,false,313034", "#003366,false,1A4570", "#1C1B1F,true,364559" })
   void aDarkCardHasTheColourItHasOnThePage(String page, boolean tinted, String expected)
      throws Exception
   {
      card(VizMark.MODERN_DARK, card -> card.setTinted(tinted));

      chart.vs().getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat()
         .setBackgroundValue(page);
      Color fill = forms((XSLFGroupShape) slide().get(0)).get(0).getFillColor();
      Color rgb = new Color(Integer.parseInt(expected, 16));
      assertTrue(Math.abs(fill.getRed() - rgb.getRed()) <= 2 &&
                    Math.abs(fill.getGreen() - rgb.getGreen()) <= 2 &&
                    Math.abs(fill.getBlue() - rgb.getBlue()) <= 2 && fill.getAlpha() == 255,
                 rgb + " but was " + fill + " " + fill.getAlpha());
   }

   @Test
   void anAuthorsTranslucentFillKeepsItsAlphaAndHasOneCoat() throws Exception {
      VSFormat format = card(VizMark.MODERN_LIGHT, card -> {}).getVSAssemblyInfo().getFormat()
         .getUserDefinedFormat();
      format.setBackgroundValue("#1C1B1F");
      format.setAlphaValue(40);
      XSLFGroupShape group = (XSLFGroupShape) slide().get(0);
      List<Color> coats = forms(group).stream().map(XSLFSimpleShape::getFillColor)
         .filter(c -> (c.getRGB() & 0xFFFFFF) == 0x1C1B1F).toList();

      assertEquals(1, coats.size(), "a second coat would be darker");
      assertEquals(102, coats.get(0).getAlpha(), 1);
   }

   @Test
   void theRoundCornersAndTheHoleOfTheBorderAreInThePaths() throws Exception {
      TextVSAssembly card = card(VizMark.MODERN_LIGHT, striped(Side.TOP, Side.LEFT));
      card.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setRoundCornerValue(20);
      List<XSLFFreeformShape> forms = forms((XSLFGroupShape) slide().get(0));

      for(int i = 0; i < 3; i++) {
         // the corner is 5.86 px in on the diagonal
         assertFalse(contains(forms.get(i), 5, 5), "part " + i);
         assertFalse(contains(forms.get(i), 215, 5), "part " + i);
      }

      assertTrue(contains(forms.get(0), 7, 7));
      assertTrue(contains(forms.get(1), 3, 50), "the left stripe");
      assertFalse(contains(forms.get(1), 6, 50), "it is 4 px wide");
      assertTrue(contains(forms.get(2), 0.5, 50));
      assertFalse(contains(forms.get(2), 110, 50), "the border is a ring");
   }

   @Test
   void theSentenceIsOnTheGroupOnly() throws Exception {
      card(VizMark.MODERN_LIGHT, card -> {});
      XSLFGroupShape group = (XSLFGroupShape) slide().get(0);
      String sentence =
         ((CTGroupShape) group.getXmlObject()).getNvGrpSpPr().getCNvPr().getDescr();

      assertTrue(sentence.startsWith("New MRR, $41,200"), sentence);
      assertEquals(1, group.getXmlObject().toString().split(Pattern.quote("descr="), -1).length - 1);
   }

   @Test
   void everyPieceOfABigCardIsThereAndNoneIsAGlyph() throws Exception {
      sheet.full("Card1", new Rectangle(43, 67, 280, 180), VizMark.MODERN_LIGHT, card -> {});
      XSLFGroupShape group = (XSLFGroupShape) slide().get(0);
      String text = String.join("|", texts(group).stream().map(XSLFTextShape::getText).toList());

      for(String piece : List.of("New MRR", "$41,200", "6.2%", "vs previous month",
                                 "82% of target $50,000"))
      {
         assertEquals(1, text.split(Pattern.quote(piece), -1).length - 1, piece + " in " + text);
      }

      assertTrue(text.codePoints().noneMatch(c -> c >= 0x2190 && c <= 0xF8FF), text);
      // the icon's 26 px circle at the content's corner, 12 % of the accent
      assertTrue(shapes(group).stream().anyMatch(s -> isNear(13, 13, 26, 26, s.getAnchor())),
                 "the circle of the icon");
      Set<Integer> ids = new HashSet<>();
      group.getShapes().forEach(s -> assertTrue(ids.add(s.getShapeId()), "one ID each"));
      assertTrue(ids.add(group.getShapeId()));
   }

   // border 1 and padding 12 above and below leave 34 px
   @Test
   void aLowCardLeavesOutTheLinesBelowItsContent() throws Exception {
      TextVSAssembly card = card(VizMark.MODERN_LIGHT, striped(Side.BOTTOM));
      card.setPixelSize(new Dimension(220, 60));
      XSLFGroupShape group = (XSLFGroupShape) slide().get(0);

      assertPart(forms(group).get(0), Color.WHITE, 0, 0, 220, 60);
      assertEquals("New MRR", texts(group).get(0).getText());
      assertTrue(texts(group).stream().noneMatch(t -> t.getText().contains("previous")));
      Rectangle2D shapes = forms(group).stream().skip(3).map(XSLFShape::getAnchor)
         .reduce(null, (a, b) -> a == null ? b : a.createUnion(b));
      assertTrue(shapes == null || shapes.getMaxY() <= (67 + 60 - 17) * 0.75 + 0.01,
                 "nothing on the stripe");
   }

   @Test
   void theArrowOfALineThatIsCutGoesWithItsText() throws Exception {
      TextVSAssembly card = card(VizMark.MODERN_LIGHT, striped(Side.TOP, Side.BOTTOM));
      XSLFGroupShape group = (XSLFGroupShape) slide().get(0);
      assertEquals(List.of("New MRR", "$41,200"),
                   texts(group).stream().map(XSLFTextShape::getText).toList());
      assertEquals(3, forms(group).size(), "fill, stripes and border");

      card.setPixelSize(new Dimension(220, 140));
      group = (XSLFGroupShape) slide().get(0);
      assertTrue(texts(group).size() > 2, "control: the line is written");
      assertEquals(4, forms(group).size(), "control: with its arrow");
   }

   @Test
   void aCardSmallerThanItsInsetsIsItsFrame() throws Exception {
      TextVSAssembly card = card(VizMark.MODERN_LIGHT, striped(Side.BOTTOM));
      card.setPixelSize(new Dimension(20, 16));
      XSLFGroupShape group = (XSLFGroupShape) slide().get(0);

      assertEquals(3, group.getShapes().size());
      assertBox(43, 67, 20, 16, group.getAnchor());
   }

   // laid out at the scaled size, its texts and stripes would leave the box
   @Test
   void aScaledDashboardIsWrittenAtItsOwnSize() throws Exception {
      TextVSAssembly card = card(VizMark.MODERN_LIGHT, striped(Side.RIGHT));
      List<String> plain = places((XSLFGroupShape) slide().get(0));
      ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).setScaledSize(new Dimension(500, 250));

      assertEquals(plain, places((XSLFGroupShape) slide().get(0)));
   }

   // the pieces break after none, one, or all of their cells
   @ParameterizedTest
   @ValueSource(ints = { 0, 1, 99 })
   void aCardThatFailsLeavesNothingAndTheOthersWhole(int whole) throws Exception {
      card(VizMark.MODERN_LIGHT, card -> {});
      sheet.full("Good", new Rectangle(300, 67, 220, 100), VizMark.MODERN_LIGHT, card -> {});
      sheet.plain("Text1", new Rectangle(300, 200, 220, 40), VizMark.MODERN_LIGHT, "after");
      List<XSLFShape> all = slide();
      List<XSLFShape> left = slide(rich -> KpiCardExportFixture.broken(rich, whole));

      assertEquals(3, all.size(), "premise");
      assertEquals(2, left.size(), "no part of its group");
      assertBox(300, 67, 220, 100, left.get(0).getAnchor());
      assertEquals(places((XSLFGroupShape) all.get(1)), places((XSLFGroupShape) left.get(0)));
      assertEquals("after", ((XSLFTextShape) left.get(1)).getText());
   }

   @Test
   void aCancelEndsTheExport() throws Exception {
      card(VizMark.MODERN_LIGHT, card -> {});
      CancelledException cancelled = new CancelledException("cancelled");

      assertSame(cancelled, assertThrows(CancelledException.class, () -> slide(rich -> {
         throw cancelled;
      })));
   }

   private TextVSAssembly card(VizMark mark, Consumer<KpiCard> settings) throws Exception {
      return sheet.full("Card1", new Rectangle(43, 67, 220, 100), mark, card -> {
         card.setIcon(null);
         card.setTargetValue(null);
         card.setTrend(KpiCard.Trend.NONE);
         settings.accept(card);
      });
   }

   private static Consumer<KpiCard> striped(Side... sides) {
      return card -> {
         card.setStripes(List.of(sides));
         card.setStripeWidth(4);
      };
   }

   private List<XSLFShape> slide() throws Exception {
      return slide(rich -> rich);
   }

   // the shapes of the only slide, after the first card's pieces were changed
   private List<XSLFShape> slide(java.util.function.UnaryOperator<ResolvedRichTitle> change)
      throws Exception
   {
      PPTExporter office = new PPTExporter();
      office.setUp();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      sheet.write(new PPTVSExporter(office, out) {
         @Override
         protected void drawCard(inetsoft.report.io.viewsheet.KpiCardDrawing card) {
            super.drawCard("Card1".equals(card.info().getAbsoluteName()) ?
               KpiCardExportFixture.withTitle(card, change.apply(card.title())) : card);
         }
      });

      XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(out.toByteArray()));
      assertEquals(1, show.getSlides().size());
      return new ArrayList<>(show.getSlides().get(0).getShapes());
   }

   private static List<XSLFSimpleShape> shapes(XSLFGroupShape group) {
      return group.getShapes().stream().filter(XSLFSimpleShape.class::isInstance)
         .map(XSLFSimpleShape.class::cast).toList();
   }

   private static List<XSLFFreeformShape> forms(XSLFGroupShape group) {
      return group.getShapes().stream().filter(XSLFFreeformShape.class::isInstance)
         .map(XSLFFreeformShape.class::cast).toList();
   }

   private static List<XSLFTextShape> texts(XSLFGroupShape group) {
      return group.getShapes().stream().filter(XSLFTextShape.class::isInstance)
         .map(XSLFTextShape.class::cast).filter(s -> !s.getText().isEmpty()).toList();
   }

   private static List<String> places(XSLFGroupShape group) {
      return group.getShapes().stream().map(
         s -> s.getClass().getSimpleName() + s.getAnchor() +
            (s instanceof XSLFTextShape text ? text.getText() : "")).toList();
   }

   private static void assertPart(XSLFSimpleShape part, Color color, int x, int y, int width,
                                  int height)
   {
      assertEquals(color, part.getFillColor());
      assertBox(43 + x, 67 + y, width, height, part.getAnchor());
   }

   private static void assertBox(int x, int y, int width, int height, Rectangle2D points) {
      assertEquals(x * 0.75, points.getX(), 0.02);
      assertEquals(y * 0.75, points.getY(), 0.02);
      assertEquals(width * 0.75, points.getWidth(), 0.02);
      assertEquals(height * 0.75, points.getHeight(), 0.02);
   }

   private static boolean isNear(int x, int y, int width, int height, Rectangle2D points) {
      return Math.abs((43 + x) * 0.75 - points.getX()) < 0.75 &&
         Math.abs((67 + y) * 0.75 - points.getY()) < 0.75 &&
         Math.abs(width * 0.75 - points.getWidth()) < 0.75 &&
         Math.abs(height * 0.75 - points.getHeight()) < 0.75;
   }

   // a point in pixels from the card's corner; PowerPoint fills by the even-odd rule
   private static boolean contains(XSLFFreeformShape form, double x, double y) {
      Path2D path = new Path2D.Double(Path2D.WIND_EVEN_ODD);
      path.append(form.getPath(), false);
      return path.contains((43 + x) * 0.75, (67 + y) * 0.75);
   }

   private static final Color ACCENT = new Color(0x0490FF);

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @BeforeEach
   void setUp() {
      sheet = new KpiCardExportFixture(chart);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private KpiCardExportFixture sheet;
}
