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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.StyleFont;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Organization;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.security.Principal;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;

/**
 * Each input of a rich title's content or lane, changed in place on a chart that already gave
 * its title height, gives the height a chart that never saw the old input gives.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleHeightInputsTest {
   @BeforeEach
   void saveContext() {
      principal = ThreadContext.getContextPrincipal();
      previousGetter = ConfigurationContext.getContext().get(GETTER_KEY);
   }

   @AfterEach
   void restoreContext() {
      ThreadContext.setContextPrincipal(principal);

      if(previousGetter == null) {
         ConfigurationContext.getContext().remove(GETTER_KEY);
      }
      else {
         ConfigurationContext.getContext().put(GETTER_KEY, previousGetter);
      }
   }

   @Test
   void aRuntimeValueSetOnTheSameRun() {
      assertFreshHeight(info -> { }, info -> run(info).getValue().setRValue(LONG));
   }

   @Test
   void aRuntimeValueSetBackGivesTheFirstHeight() {
      ChartVSAssemblyInfo info = chart();
      DynamicValue2 value = run(info).getValue();
      int first = info.getTitleHeight();

      value.setRValue(LONG);
      int wrapped = info.getTitleHeight();
      value.setRValue(SHORT);

      assertNotEquals(first, wrapped, "precondition: the long value wraps");
      assertSame(value, run(info).getValue(), "precondition: the same value object");
      assertEquals(first, info.getTitleHeight());
   }

   @Test
   void aHighlightMatch() {
      assertFreshHeight(info -> {
         RunHighlight big = new RunHighlight();
         big.setName("Big");
         big.setFont(new Font("Dialog", Font.BOLD, 32));
         RunHighlightGroup group = new RunHighlightGroup();
         group.addHighlight("Big", big);
         run(info).setHighlightGroup(group);
      }, info -> run(info).setMatchName("Big"));
   }

   @Test
   void aSeriesPresence() {
      assertFreshHeight(info -> {
         TextRun west = new TextRun("r2", "West");
         west.setBreakBefore(true);
         west.setHideWhenEmpty(true);
         west.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
         info.getRichTitle().getCells().get(0).getRuns().add(west);
      }, info -> info.getRichTitle().getCells().get(0).getRuns().get(1).setSeriesPresent(false));
   }

   @Test
   void aTitleFontSize() {
      assertFreshHeight(info -> { }, info ->
         info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getUserDefinedFormat()
            .setFont(new StyleFont("Dialog", Font.BOLD, 32)));
   }

   @Test
   void aTitleFontScale() {
      assertFreshHeight(info -> run(info).setFont(new Font("Dialog", Font.BOLD, 12)),
                        info -> info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH)
                           .setRScaleFont(3));
   }

   @Test
   void theDarkLook() {
      assertFreshTitle(
         info -> run(info).setForeground(RunColor.tone(Tone.of("good"))),
         info -> info.setVizMark(VizMark.MODERN_DARK));
   }

   @Test
   void theSeriesColours() {
      assertFreshTitle(
         info -> {
            run(info).setForeground(RunColor.series(SeriesKey.value("Region", "West")));
            info.setSeriesColors(key -> Color.RED);
         },
         info -> info.setSeriesColors(key -> Color.BLUE));
   }

   @Test
   void aTextIdOfTheRun() {
      Map<String, String> texts = new HashMap<>();
      texts.put("rtLong", LONG);
      installReportCatalogs(texts, texts);

      assertFreshHeight(info -> { }, info -> setId(info, "rtLong"));
   }

   @Test
   void aTranslationReloadedInTheSameCatalog() {
      Map<String, String> texts = new HashMap<>();
      texts.put("rtTitle", SHORT);
      installReportCatalogs(texts, texts);

      assertFreshHeight(info -> setId(info, "rtTitle"), info -> texts.put("rtTitle", LONG));
   }

   @Test
   void theUsersLocale() {
      Map<String, String> english = new HashMap<>();
      english.put("rtTitle", SHORT);
      Map<String, String> german = new HashMap<>();
      german.put("rtTitle", LONG);
      installReportCatalogs(english, german);
      XPrincipal user = new XPrincipal(
         new IdentityID("u1", Organization.getDefaultOrganizationID()));
      user.setProperty(XPrincipal.LOCALE, "en");
      ThreadContext.setContextPrincipal(user);

      assertFreshHeight(info -> setId(info, "rtTitle"),
                        info -> user.setProperty(XPrincipal.LOCALE, "de"));
   }

   @Test
   void theLaneWidth() {
      ChartVSAssemblyInfo info = chart(LONG);
      int wide = chart(LONG).getTitleHeight(2000);
      int narrow = chart(LONG).getTitleHeight(WIDTH);

      assertNotEquals(wide, narrow, "precondition: the long value wraps only when narrow");

      for(int width : new int[] { 2000, WIDTH, 2000, WIDTH }) {
         assertEquals(width == WIDTH ? narrow : wide, info.getTitleHeight(width), "" + width);
      }
   }

   @Test
   void theTitlePadding() {
      assertFreshHeight(info -> { }, info ->
         info.setTitlePadding(new Insets(14, 8, 14, 8), CompositeValue.Type.CSS));
   }

   @Test
   void theDashboardDensity() {
      assertFreshHeight(info -> { }, info ->
         info.getViewsheet().getViewsheetInfo().setVizDensity("comfortable"));
   }

   @Test
   void theAuthorsHeight() {
      ChartVSAssemblyInfo info = chart();
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(40);
      int lane = info.getRichTitleLaneWidth(WIDTH);
      assertEquals(40, info.resolveRichTitle(lane).getLaneHeight());

      info.setTitleHeightValue(56);

      assertEquals(56, info.resolveRichTitle(lane).getLaneHeight());
      ChartVSAssemblyInfo fresh = chart();
      fresh.setUserTitleHeight(true);
      fresh.setTitleHeightValue(56);
      assertEquals(fresh.getTitleHeight(), info.getTitleHeight());
   }

   // the height after the change equals a new chart's, and the change moves it
   private void assertFreshHeight(Consumer<ChartVSAssemblyInfo> setup,
                                  Consumer<ChartVSAssemblyInfo> change)
   {
      ChartVSAssemblyInfo info = chart();
      setup.accept(info);
      int before = info.getTitleHeight();
      assertEquals(before, info.getTitleHeight());

      change.accept(info);
      int after = info.getTitleHeight();

      ChartVSAssemblyInfo fresh = chart();
      setup.accept(fresh);
      change.accept(fresh);
      assertNotEquals(before, fresh.getTitleHeight(), "precondition: the change moves the height");
      assertEquals(fresh.getTitleHeight(), after);
   }

   // a change of colour only: the height a new chart gives, from a title resolved again
   private void assertFreshTitle(Consumer<ChartVSAssemblyInfo> setup,
                                 Consumer<ChartVSAssemblyInfo> change)
   {
      ChartVSAssemblyInfo info = chart();
      setup.accept(info);
      int before = info.getTitleHeight();
      Color beforeColor = firstColor(info);

      change.accept(info);
      int after = info.getTitleHeight();

      ChartVSAssemblyInfo fresh = chart();
      setup.accept(fresh);
      change.accept(fresh);
      assertNotEquals(beforeColor, firstColor(fresh), "precondition: the change recolours");
      assertEquals(firstColor(fresh), firstColor(info));
      assertEquals(fresh.getTitleHeight(), after);
      assertEquals(before, after);
   }

   private static Color firstColor(ChartVSAssemblyInfo info) {
      return info.resolveRichTitle().getCells().get(0).getLines().get(0).getRuns().get(0)
         .getAwtColor();
   }

   private void installReportCatalogs(Map<String, String> english, Map<String, String> german) {
      Catalog en = catalog(english);
      Catalog de = catalog(german);
      Catalog.CatalogGetter before = Catalog.getCatalogGetter();
      Catalog.setCatalogGetter((user, type) -> {
         if(!Catalog.REPORT.equals(type)) {
            return before.getCatalog(user, type);
         }

         return user instanceof XPrincipal &&
            "de".equals(((XPrincipal) user).getProperty(XPrincipal.LOCALE)) ? de : en;
      });
   }

   // a catalog that reads its texts from the map each time
   private static Catalog catalog(Map<String, String> texts) {
      return mock(Catalog.class, inv -> "getIDString".equals(inv.getMethod().getName()) ?
         texts.get((String) inv.getArgument(0)) : RETURNS_DEFAULTS.answer(inv));
   }

   private static void setId(ChartVSAssemblyInfo info, String id) {
      info.getViewsheet().getViewsheetInfo().setLocalID(CHART + "^_^Run.r1", id);
   }

   private static TextRun run(ChartVSAssemblyInfo info) {
      return (TextRun) info.getRichTitle().getCells().get(0).getRuns().get(0);
   }

   private static ChartVSAssemblyInfo chart() {
      return chart(SHORT);
   }

   // a marked chart in a viewsheet, its title one cell of one run in the title font
   private static ChartVSAssemblyInfo chart(String text) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      vs.addAssembly(chart);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      // a title font whose two lines are taller than the lane's minimum height, whatever the
      // line height of the system's fonts: the logical Dialog font has lines of 13 pixels at 12
      // points on some of them, and two of those are exactly the minimum
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getUserDefinedFormat()
         .setFont(new StyleFont("Dialog", Font.PLAIN, 18));
      info.setPixelSize(new Dimension(WIDTH, 300));
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(3);
      cell.getRuns().add(new TextRun("r1", text));
      title.getCells().add(cell);
      info.setRichTitle(title);
      return info;
   }

   private Principal principal;
   private Object previousGetter;

   private static final String GETTER_KEY = Catalog.class.getName() + ".catalogGetter";
   private static final String CHART = "Chart1";
   private static final int WIDTH = 240;
   private static final String SHORT = "Revenue";
   private static final String LONG =
      "Revenue by region and quarter for the current fiscal year";
}
