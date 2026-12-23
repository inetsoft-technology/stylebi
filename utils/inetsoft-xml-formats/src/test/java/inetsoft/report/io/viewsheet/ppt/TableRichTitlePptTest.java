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
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.apache.poi.xslf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.openxmlformats.schemas.presentationml.x2006.main.CTGroupShape;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A table's rich title on a slide: one group of text boxes over the empty title cell.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class TableRichTitlePptTest {
   @BeforeEach
   void setUp() {
      source = chart.chart();
      sheet = chart.vs();
      sheet.removeAssembly(TitleRunScriptFixture.CHART);
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   // no offset or padding is a whole number of points
   @ParameterizedTest
   @CsvSource({ "TABLE,true,false", "TABLE,false,true", "CROSSTAB,true,true",
                "CROSSTAB,false,false", "FREEHAND,true,false", "FREEHAND,false,false" })
   void theTitleIsOneGroupOnItsLaneAndTheRestIsThePlainTwins(RichTitleTable kind, boolean match,
                                                            boolean shrink) throws Exception
   {
      TableDataVSAssemblyInfo info = add(kind);
      info.setShrinkValue(shrink);
      info.setPadding(new Insets(5, 7, 5, 7));
      info.getRichTitle().setAltTextValue(SENTENCE);
      int lane = info.getTitleHeight();
      List<XSLFShape> rich = export(match, false);
      List<XSLFGroupShape> groups = groups(rich);
      assertEquals(1, groups.size());
      XSLFGroupShape group = groups.get(0);
      Insets insets = info.getRichTitleInsets();

      assertEquals(List.of("Quarterly", "Net revenue"), texts(group));
      assertEquals((42 + 7 + insets.left) * 0.75, group.getAnchor().getX(), 0.01);
      assertEquals((62 + 5 + insets.top) * 0.75, group.getAnchor().getY(), 0.01);
      assertEquals((lane - insets.top - insets.bottom) * 0.75, group.getAnchor().getHeight(), 0.01);
      assertEquals(SENTENCE, ((CTGroupShape) group.getXmlObject()).getNvGrpSpPr().getCNvPr()
         .getDescr());
      assertEquals(1, rich.stream()
         .filter(s -> s.getXmlObject().toString().contains(SENTENCE)).count(), "read once");
      assertTrue(group.getShapes().stream().noneMatch(s -> s instanceof XSLFPictureShape));

      info.setRichTitle(null);
      info.setTitleValue("");
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(lane);
      List<XSLFShape> twin = export(match, false);
      rich.remove(group);
      assertTrue(twin.size() > 3, "premise: a title cell and rows");
      assertEquals(places(twin), places(rich));
   }

   @Test
   void aTitleTallerThanTheCardEndsWithTheCard() throws Exception {
      TableDataVSAssemblyInfo info = add(RichTitleTable.TABLE);
      info.setPixelSize(new Dimension(400, 100));
      info.setPadding(new Insets(5, 7, 5, 7));
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(300);
      Insets insets = info.getRichTitleInsets();
      Rectangle2D title = groups(export(true, false)).get(0).getAnchor();

      assertEquals((100 - 10 - insets.top - insets.bottom) * 0.75, title.getHeight(), 0.01);
   }

   @Test
   void aTitleThatFailsLeavesItsLaneAndTheRows() throws Exception {
      add(RichTitleTable.TABLE);
      List<XSLFShape> good = export(true, false);
      good.removeAll(groups(good));
      List<XSLFShape> bad = export(true, true);

      assertEquals(List.of(), groups(bad));
      assertEquals(places(good), places(bad));
   }

   private TableDataVSAssemblyInfo add(RichTitleTable kind) {
      RichTitle title = TitleRunScriptFixture.title(new TextRun("r0", "Quarterly"));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleRunScriptFixture.cell(title, 1, 0, new TextRun("r1", "Net revenue"));
      TableDataVSAssemblyInfo info =
         kind.add(source, "Orders1", title).getTableDataVSAssemblyInfo();
      info.setPixelOffset(new Point(42, 62));

      if(info instanceof TableVSAssemblyInfo plain) {
         plain.setMaxRows(20);
      }

      return info;
   }

   // the shapes of the only slide
   private List<XSLFShape> export(boolean match, boolean fail) throws Exception {
      PPTExporter office = new PPTExporter();
      office.setUp();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PPTVSExporter exporter = new PPTVSExporter(office, out) {
         @Override
         protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                      ResolvedRichTitle rich, Insets insets, String alt)
         {
            if(fail) {
               throw new IllegalStateException("title");
            }

            super.drawRichTitle(info, box, rich, insets, alt);
         }
      };
      exporter.setMatchLayout(match);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();

      XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(out.toByteArray()));
      assertEquals(1, show.getSlides().size());
      return new ArrayList<>(show.getSlides().get(0).getShapes());
   }

   private static List<XSLFGroupShape> groups(List<XSLFShape> shapes) {
      return shapes.stream().filter(s -> s instanceof XSLFGroupShape)
         .map(s -> (XSLFGroupShape) s).toList();
   }

   private static List<String> texts(XSLFGroupShape group) {
      return group.getShapes().stream().filter(s -> s instanceof XSLFTextBox)
         .map(s -> ((XSLFTextBox) s).getText()).toList();
   }

   private static List<String> places(List<XSLFShape> shapes) {
      return shapes.stream().map(
         s -> s.getClass().getSimpleName() + " " + s.getAnchor() + " " +
            (s instanceof XSLFTextShape text ? text.getText() : "")).toList();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private ChartVSAssembly source;
   private Viewsheet sheet;
   private static final String SENTENCE = "Net revenue by quarter";
}
