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

import inetsoft.report.TableDataPath;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.UserEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.Tool;
import inetsoft.web.portal.ShellDarkMode;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.awt.Color;
import java.awt.Font;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

/**
 * Bug #85300: the Follow portal theme of a dashboard. Storage (vizTheme), the canonical light
 * state every write goes through, the resolve rule, the marked-only restriction and the
 * invariants of stamping.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class FollowPortalTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
   }

   // ---- storage: round trip, absent ----

   @Test
   void followRoundTrips() throws Exception {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);

      assertTrue(write(info).contains("vizTheme=\"follow\""));
      assertEquals("follow", reparse(info).getVizTheme());
      assertTrue(reparse(info).isVizThemeFollow());
   }

   @Test
   void anAbsentThemeWritesNoAttributeAndParsesAsNull() throws Exception {
      ViewsheetInfo info = new ViewsheetInfo();

      assertFalse(write(info).contains("vizTheme"),
                  "a dashboard fixed by its own mark keeps byte-identical XML");
      assertNull(reparse(info).getVizTheme());
      assertFalse(reparse(info).isVizThemeFollow());
   }

   @Test
   void onlyFollowIsAStoredValue() throws Exception {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setVizTheme("dark");
      assertNull(info.getVizTheme());

      info.setVizTheme("follow");
      info.setVizTheme("");
      assertNull(info.getVizTheme(), "empty clears the setting");

      info.setVizTheme("follow\" x=\"1");
      assertNull(info.getVizTheme(), "a client value never reaches the stored XML unvalidated");
   }

   @Test
   void theThemeSurvivesAClone() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);

      assertTrue(((ViewsheetInfo) info.clone()).isVizThemeFollow());
   }

   // ---- canonical state on write ----

   @Test
   void aStampedFollowSheetIsWrittenLightAndTheLiveCopyStaysDark() {
      Viewsheet vs = followSheet();
      // a clone, not the sheet itself: the file written for a stamped sheet is one
      String never = xml(vs.clone());

      FollowPortal.stamp(vs, VizMark.MODERN_DARK);
      assertEquals(VizMark.MODERN_DARK, vs.getVSAssemblyInfo().getVizMark());
      String stamped = xml(vs);

      Viewsheet written = VSUtil.forDesignPersist(vs);

      assertNotSame(vs, written);
      assertEquals(never, xml(written), "the canonical file equals a never-stamped one");
      assertTrue(xml(written).contains("vizTheme=\"follow\""));
      assertEquals(VizMark.MODERN_LIGHT, written.getVSAssemblyInfo().getVizMark());
      assertEquals(VizMark.MODERN_LIGHT,
                   written.getAssembly("Text1").getVSAssemblyInfo().getVizMark());
      assertEquals(stamped, xml(vs), "the live copy is not touched by the write");
      assertEquals(VizMark.MODERN_DARK, vs.getAssembly("Text1").getVSAssemblyInfo().getVizMark());
   }

   @Test
   void anUnstampedFollowSheetIsWrittenAsItIs() {
      Viewsheet vs = followSheet();

      assertSame(vs, VSUtil.forDesignPersist(vs));
   }

   @Test
   void aDarkSheetThatIsNotFollowIsWrittenDark() {
      Viewsheet vs = followSheet();
      vs.getViewsheetInfo().setVizTheme(null);
      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);

      Viewsheet written = VSUtil.forDesignPersist(vs);

      assertSame(vs, written);
      assertEquals(VizMark.MODERN_DARK, written.getVSAssemblyInfo().getVizMark());
      assertFalse(xml(written).contains("vizTheme"));
   }

   @Test
   void theCanonicalWriteKeepsAClassicAssemblyClassic() {
      Viewsheet vs = followSheet();
      FollowPortal.stamp(vs, VizMark.MODERN_DARK);

      Viewsheet written = VSUtil.forDesignPersist(vs);

      assertNull(written.getAssembly("Classic").getVSAssemblyInfo().getVizMark());
   }

   // ---- resolve rule ----

   @Test
   void theEffectiveMarkIsDarkOnlyForADarkShell() {
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(null, false));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(null, false));
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(null, true),
                   "a custom theme keeps its own look and is never dark");
   }

   @Test
   void theUsersOwnChoiceDecidesUnlessTheOrgLocksIt() {
      Principal user = () -> "alice~;~host-org";

      try(MockedStatic<UserEnv> userEnv = mockStatic(UserEnv.class)) {
         userEnv.when(() -> UserEnv.getProperty(any(Principal.class),
                                                eq(ShellDarkMode.USER_PREFERENCE)))
            .thenReturn(ShellDarkMode.DARK);

         assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(user, false));

         SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
         assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(user, false),
                      "the org lock wins over the user's choice");
      }
   }

   @Test
   void aFollowSheetIsStampedForTheUserAndNothingElseIs() {
      Viewsheet follow = followSheet();
      String light = xml(follow);

      assertEquals(0, FollowPortal.stamp(follow, (Principal) null),
                   "no principal is not stamped");
      assertEquals(light, xml(follow));
      assertEquals(0, FollowPortal.stamp(follow, (VizMark) null));

      assertTrue(FollowPortal.stamp(follow, VizMark.MODERN_DARK) > 0);
      assertEquals(VizMark.MODERN_DARK, follow.getVSAssemblyInfo().getVizMark());

      Viewsheet fixed = followSheet();
      fixed.getViewsheetInfo().setVizTheme(null);
      String before = xml(fixed);

      assertEquals(0, FollowPortal.stamp(fixed, VizMark.MODERN_DARK),
                   "a dashboard that is not Follow keeps its own mark");
      assertEquals(before, xml(fixed));
   }

   @Test
   void thePageClassFollowsTheStampedThemeOfAFollowSheetOnly() {
      Viewsheet follow = followSheet();
      assertFalse(FollowPortal.pageDark(follow, true), "canonical light, whatever the org says");

      FollowPortal.stamp(follow, VizMark.MODERN_DARK);
      assertTrue(FollowPortal.pageDark(follow, false));

      Viewsheet fixed = followSheet();
      fixed.getViewsheetInfo().setVizTheme(null);
      assertTrue(FollowPortal.pageDark(fixed, true));
      assertFalse(FollowPortal.pageDark(fixed, false));
   }

   // ---- marked-only restriction ----

   @Test
   void onlyMarkedInfosMove() {
      Viewsheet vs = followSheet();

      int touched = VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_DARK);

      assertTrue(touched > 0);
      assertEquals(VizMark.MODERN_DARK, vs.getVSAssemblyInfo().getVizMark());
      assertEquals(VizMark.MODERN_DARK, vs.getAssembly("Text1").getVSAssemblyInfo().getVizMark());
      assertNull(vs.getAssembly("Classic").getVSAssemblyInfo().getVizMark(),
                 "a classic assembly stays classic");
      assertEquals(0, VizModernizeUtil.applyMarkToMarked(vs, null));
   }

   @Test
   void anEmbeddedDashboardsContentKeepsItsOwnMarkAndValues() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      Viewsheet vs = new Viewsheet();
      Viewsheet embedded = new Viewsheet();
      embedded.getVSAssemblyInfo().setName("Emb");
      TextVSAssembly inner = new TextVSAssembly(embedded, "Inner");
      embedded.addAssembly(inner);
      inner.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(embedded);
      VizModernizeUtil.modernize(vs, VizMark.MODERN_LIGHT);
      inner.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      String innerXml = xml(inner.getVSAssemblyInfo());

      VizModernizeUtil.applyMarkToMarked(vs, VizMark.MODERN_DARK);

      assertEquals(VizMark.MODERN_LIGHT, inner.getVSAssemblyInfo().getVizMark());
      assertEquals(innerXml, xml(inner.getVSAssemblyInfo()));
   }

   // ---- invariants of stamping, every assembly type ----

   /** Every concrete assembly a dashboard can hold (annotations hang off other assemblies). */
   private static final Class<?>[] TYPES = {
      TextVSAssembly.class, TableVSAssembly.class, CrosstabVSAssembly.class,
      CalcTableVSAssembly.class, EmbeddedTableVSAssembly.class, ChartVSAssembly.class,
      SelectionListVSAssembly.class, SelectionTreeVSAssembly.class, TimeSliderVSAssembly.class,
      CurrentSelectionVSAssembly.class, CalendarVSAssembly.class, GaugeVSAssembly.class,
      CylinderVSAssembly.class, ThermometerVSAssembly.class, SlidingScaleVSAssembly.class,
      SliderVSAssembly.class, SpinnerVSAssembly.class, CheckBoxVSAssembly.class,
      RadioButtonVSAssembly.class, ComboBoxVSAssembly.class, TextInputVSAssembly.class,
      SubmitVSAssembly.class, ImageVSAssembly.class, LineVSAssembly.class, OvalVSAssembly.class,
      RectangleVSAssembly.class, TabVSAssembly.class, GroupContainerVSAssembly.class,
      PageBreakVSAssembly.class
   };

   @Test
   void revertToClassicEndsFollowingThePortal() {
      Viewsheet vs = followSheet();
      assertTrue(FollowPortal.isFollow(vs));

      VizModernizeUtil.revert(vs);

      assertFalse(FollowPortal.isFollow(vs),
                  "a classic dashboard follows nothing, so a later Modernize is not re-stamped");
      assertNull(vs.getViewsheetInfo().getVizTheme());
   }

   @Test
   void stampingKeepsAuthorValuesAndGeometryInBothDirections() {
      List<String> problems = new ArrayList<>();

      for(boolean authorBefore : new boolean[] { false, true }) {
         for(Class<?> type : TYPES) {
            checkType(type, authorBefore, problems);
         }
      }

      assertTrue(problems.isEmpty(), problems.toString());
   }

   private void checkType(Class<?> type, boolean authorBefore, List<String> problems) {
      String n = nameOf(type);
      String tag = n + (authorBefore ? " (author before)" : " (author after)");
      Viewsheet vs = build(type, authorBefore);
      vs.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);
      List<String> user0 = userFormats(vs, n);
      String geom0 = geom(vs, n);
      String xml0 = xml(vs.clone());

      FollowPortal.stamp(vs, VizMark.MODERN_DARK);

      if(!user0.equals(userFormats(vs, n))) {
         problems.add(tag + " author format changed by dark stamp");
      }

      if(!geom0.equals(geom(vs, n))) {
         problems.add(tag + " size/position changed by dark stamp");
      }

      if(FollowPortal.stamp(vs, VizMark.MODERN_DARK) != 0) {
         problems.add(tag + " stamping to the theme in force touched something");
      }

      // the write path: canonical light, with the live copy still dark
      Viewsheet written = VSUtil.forDesignPersist(vs);

      if(!user0.equals(userFormats(written, n)) || !geom0.equals(geom(written, n))) {
         problems.add(tag + " author format or geometry changed in the canonical file");
      }

      // a selection list or tree authored after the first seed has format slots whose written
      // order, not value, differs between two clones (the values are compared above)
      boolean selection = type == SelectionListVSAssembly.class ||
         type == SelectionTreeVSAssembly.class;

      if(!(selection && !authorBefore) && !xml0.equals(xml(written))) {
         problems.add(tag + " canonical file differs from a never-stamped one: "
                         + diffs(xml0, xml(written)) + " NOW " + diffs(xml(written), xml0));
      }

      if(VizMark.MODERN_DARK != vs.getVSAssemblyInfo().getVizMark()) {
         problems.add(tag + " live copy was put back to light by the write");
      }

      FollowPortal.stamp(vs, VizMark.MODERN_LIGHT);

      if(!user0.equals(userFormats(vs, n)) || !geom0.equals(geom(vs, n))) {
         problems.add(tag + " author format or geometry changed by the light stamp");
      }

      if(FollowPortal.stamp(vs, VizMark.MODERN_LIGHT) != 0) {
         problems.add(tag + " second light stamp touched something");
      }
   }

   /**
    * The real sequence: a saved dashboard is loaded from its file, stamped dark for the author's
    * shell, and written again. The file must equal the one a light shell writes.
    */
   @Test
   void aLoadedDashboardStampedDarkIsWrittenAsTheLightFileWas() throws Exception {
      List<String> problems = new ArrayList<>();

      for(Class<?> type : TYPES) {
         if(type == PageBreakVSAssembly.class) {
            continue; // has no default constructor, so a file cannot be loaded
         }

         Viewsheet built = build(type, true);
         built.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);
         String file = xml(built);

         Viewsheet loaded = load(file);
         String lightSaved = xml(loaded);
         FollowPortal.stamp(loaded, VizMark.MODERN_DARK, true);
         String written = xml(VSUtil.forDesignPersist(loaded));

         String lightAgain = xml(load(lightSaved));

         if(!canon(lightAgain).equals(canon(written))) {
            problems.add(nameOf(type) + ": " + diffs(lightAgain, written) + " NOW " +
                            diffs(written, lightAgain));
         }
      }

      assertTrue(problems.isEmpty(), problems.toString());
   }

   /**
    * Saved example dashboards (classic, many assemblies) taken through what the Composer does:
    * Modern on and Follow in the dialog, a save, a load, the dark stamp, a save again.
    */
   @ParameterizedTest
   @ValueSource(strings = { "follow-table.xml" })
   void aSavedClassicDashboardMadeFollowIsWrittenAsTheLightFileWas(String resource) throws Exception {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      String saved;

      try(java.io.InputStream in = getClass().getResourceAsStream(resource)) {
         saved = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
      }

      Element root = Tool.parseXML(new StringReader(saved)).getDocumentElement();
      Viewsheet vs = new Viewsheet();
      vs.parseXML((Element) root.getElementsByTagName("assembly").item(0));
      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);
      vs.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);
      String lightFile = xml(vs);

      Viewsheet loaded = load(lightFile);
      String lightSaved = xml(loaded);
      FollowPortal.stamp(loaded, VizMark.MODERN_DARK, true);
      String written = xml(VSUtil.forDesignPersist(loaded));

      // what the light shell's save would hold once read back; one more read-write is needed
      // because a few empty dynamic values (a combo box's min date) are not byte stable
      String lightAgain = xml(load(lightSaved));
      assertEquals(canon(lightAgain), canon(written), diffs(lightAgain, written));
      assertEquals(VizMark.MODERN_DARK, loaded.getVSAssemblyInfo().getVizMark(),
                   "the live copy stays dark");

      // an edit after the stamp is written canonical too, by re-seeding
      loaded.getViewsheetInfo().setDescription("edited after the stamp");
      String edited = xml(VSUtil.forDesignPersist(loaded));
      assertTrue(edited.contains("modern-light"));
      assertFalse(edited.contains("modern-dark"));
      assertTrue(edited.contains("edited after the stamp"));
   }

   /** The toolbar action order is a set order, which differs between two clones. */
   private static String canon(String xml) {
      return xml.replaceAll("<!\\[CDATA\\[[A-Za-z_^ ]*Toolbar:fixed\\]\\]>", "<TB/>");
   }

   private Viewsheet load(String file) throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.parseXML(Tool.parseXML(new StringReader(file)).getDocumentElement());
      return vs;
   }

   // ---- helpers ----

   private static String nameOf(Class<?> c) {
      return c.getSimpleName().replace("VSAssembly", "");
   }

   /** A modern light Follow dashboard: a text, a table, a chart and a classic text. */
   private Viewsheet followSheet() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      vs.addAssembly(new TableVSAssembly(vs, "Table1"));
      vs.addAssembly(new ChartVSAssembly(vs, "Chart1"));
      vs.addAssembly(new TextVSAssembly(vs, "Classic"));

      for(String name : new String[] { "Text1", "Table1", "Chart1", "Classic" }) {
         vs.getAssembly(name).getVSAssemblyInfo().initDefaultFormat();
      }

      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      VizModernizeUtil.modernize(vs, VizMark.MODERN_LIGHT);
      vs.getAssembly("Classic").getVSAssemblyInfo().setVizMark(null);
      vs.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);
      return vs;
   }

   private Viewsheet build(Class<?> type, boolean authorBefore) {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      String n = nameOf(type);

      try {
         VSAssembly a = (VSAssembly) type.getConstructor(Viewsheet.class, String.class)
            .newInstance(vs, n);
         vs.addAssembly(a);
         a.getVSAssemblyInfo().initDefaultFormat();
      }
      catch(ReflectiveOperationException e) {
         throw new IllegalStateException("cannot build " + n, e);
      }

      if(authorBefore) {
         authorSet(vs, n);
      }

      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      VizModernizeUtil.modernize(vs, VizMark.MODERN_LIGHT);

      if(!authorBefore) {
         authorSet(vs, n);
      }

      return vs;
   }

   /** Author values on the object format and on every part format (title, cells, ...). */
   private void authorSet(Viewsheet vs, String n) {
      VSAssemblyInfo info = vs.getAssembly(n).getVSAssemblyInfo();
      List<VSCompositeFormat> all = new ArrayList<>();
      all.add(info.getFormat());

      for(TableDataPath p : info.getFormatInfo().getPaths()) {
         all.add(info.getFormatInfo().getFormat(p));
      }

      int i = 0;

      for(VSCompositeFormat f : all) {
         VSFormat user = f.getUserDefinedFormat();
         user.setForegroundValue("#" + String.format("%06X", 0x112233 + i));
         user.setBackgroundValue("#" + String.format("%06X", 0xAABB00 + i));
         user.setFontValue(new Font("Serif", Font.BOLD, 17 + (i % 5)));
         user.setBorderColorsValue(
            new BorderColors(Color.RED, Color.GREEN, Color.BLUE, Color.ORANGE));
         i++;
      }
   }

   private static String userFmt(VSCompositeFormat f) {
      VSFormat u = f.getUserDefinedFormat();
      BorderColors b = u.getBorderColorsValue();
      return u.getForegroundValue() + "|" + u.getBackgroundValue() + "|" + u.getFontValue() + "|" +
         (b == null ? null : b.topColor + "," + b.bottomColor + "," + b.leftColor + "," +
            b.rightColor);
   }

   /** Path and author value of every format, sorted: two paths can print the same. */
   private static List<String> userFormats(Viewsheet vs, String n) {
      VSAssemblyInfo info = vs.getAssembly(n).getVSAssemblyInfo();
      List<String> m = new ArrayList<>();
      m.add("<object> " + userFmt(info.getFormat()));

      for(TableDataPath p : info.getFormatInfo().getPaths()) {
         m.add(p + " " + userFmt(info.getFormatInfo().getFormat(p)));
      }

      Collections.sort(m);
      return m;
   }

   private static String geom(Viewsheet vs, String n) {
      VSAssemblyInfo info = vs.getAssembly(n).getVSAssemblyInfo();
      return info.getPixelSize() + "@" + info.getPixelOffset();
   }

   private static String xml(Viewsheet vs) {
      StringWriter buf = new StringWriter();
      PrintWriter w = new PrintWriter(buf);
      vs.writeXML(w);
      w.flush();
      return buf.toString();
   }

   private static String xml(VSAssemblyInfo info) {
      StringWriter buf = new StringWriter();
      PrintWriter w = new PrintWriter(buf);
      info.writeXML(w);
      w.flush();
      return buf.toString();
   }

   private static String diffs(String a, String b) {
      Set<String> sb = new HashSet<>(Arrays.asList(b.split("<")));
      List<String> out = new ArrayList<>();

      for(String s : a.split("<")) {
         if(!sb.contains(s)) {
            out.add("<" + (s.length() > 400 ? s.substring(0, 400) : s));
         }
      }

      return out.isEmpty() ? "(only in the other)" : out.toString();
   }

   private static String write(ViewsheetInfo info) {
      StringWriter buf = new StringWriter();
      PrintWriter w = new PrintWriter(buf);
      info.writeXML(w);
      w.flush();
      return buf.toString();
   }

   private static ViewsheetInfo reparse(ViewsheetInfo info) throws Exception {
      Element elem = Tool.parseXML(new StringReader(write(info))).getDocumentElement();
      ViewsheetInfo parsed = new ViewsheetInfo();
      parsed.parseXML(elem);
      return parsed;
   }
}
