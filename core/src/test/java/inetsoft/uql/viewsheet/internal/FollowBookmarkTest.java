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
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85409 (criteria 1, 6): a bookmark of a Follow dashboard, saved in one appearance and opened
 * in the other, shows the appearance of the viewing user and nothing of the saving session: the
 * sheet it makes equals the one a bookmark saved in the viewing appearance makes, for every
 * assembly type, and no author format value, size or position moves. The bookmark state is parsed
 * the way RuntimeViewsheet.gotoBookmark and the bookmark exports do (VSBookmark.getBookmark on a
 * clone of the live sheet).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                              inetsoft.test.SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class FollowBookmarkTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
   }

   // 1a, 1b, 1c, 6a, 6b, 6c, in both directions
   @Test
   void aBookmarkOpensInTheViewingAppearanceWhicheverItWasSavedIn() {
      List<String> problems = new ArrayList<>();

      for(Class<?> type : TYPES) {
         if(type == PageBreakVSAssembly.class) {
            continue; // has no state of its own
         }

         for(VizMark viewing : VizMark.values()) {
            check(type, viewing, problems);
         }
      }

      assertTrue(problems.isEmpty(), problems.toString());
   }

   private void check(Class<?> type, VizMark viewing, List<String> problems) {
      String n = nameOf(type);
      String tag = n + " viewed " + viewing;
      Viewsheet base = build(type, true);
      base.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);
      Viewsheet saved = (Viewsheet) base.clone();
      Viewsheet savedDark = (Viewsheet) base.clone();
      FollowPortal.stamp(savedDark, VizMark.MODERN_DARK);
      VSBookmark bookmarks = new VSBookmark();
      bookmarks.addBookmark("bmLight", saved, VSBookmarkInfo.PRIVATE, false, true);
      bookmarks.addBookmark("bmDark", savedDark, VSBookmarkInfo.PRIVATE, false, true);
      List<String> user0 = userFormats(base, n);
      String geom0 = geom(base, n);

      // the runtime of the viewing user, stamped as part 1 does at the open
      Viewsheet live = (Viewsheet) base.clone();
      FollowPortal.stamp(live, viewing);
      Viewsheet fromLight = bookmarks.getBookmark("bmLight", (Viewsheet) live.clone());
      Viewsheet fromDark = bookmarks.getBookmark("bmDark", (Viewsheet) live.clone());

      for(Viewsheet opened : new Viewsheet[] { fromLight, fromDark }) {
         String which = opened == fromLight ? " from bmLight" : " from bmDark";

         if(viewing != opened.getAssembly(n).getVSAssemblyInfo().getVizMark()) {
            problems.add(tag + which + ": mark " +
                            opened.getAssembly(n).getVSAssemblyInfo().getVizMark());
         }

         if(!user0.equals(userFormats(opened, n))) {
            problems.add(tag + which + ": an author format value changed");
         }

         if(!geom0.equals(geom(opened, n))) {
            problems.add(tag + which + ": size or position changed");
         }
      }

      if(!xml(fromLight).equals(xml(fromDark))) {
         problems.add(tag + ": a look value of the saving session is left: " +
                         diffs(xml(fromDark), xml(fromLight)) + " BUT LIGHT-SAVED HAS " +
                         diffs(xml(fromLight), xml(fromDark)));
      }
   }

   // 3a, 3b, 3d, V11: the canonical light copy of an export of a Follow dashboard seen dark draws
   // the colours of one that was never darkened, for every assembly type (the effective text and
   // fill of the object and of every part format, the selection list items among them)
   @Test
   void theCanonicalLightExportCopyHasTheColoursOfANeverDarkenedSheet() throws Exception {
      List<String> problems = new ArrayList<>();

      // a sheet saved from the light shell holds Dialog fonts, one saved from the dark shell Roboto
      for(boolean dialog : new boolean[] { true, false }) {
      for(Class<?> type : TYPES) {
         if(type == PageBreakVSAssembly.class) {
            continue;
         }

         String n = nameOf(type);
         Viewsheet built = build(type, false);
         built.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);

         if(dialog) {
            VSAssemblyInfo info = built.getAssembly(n).getVSAssemblyInfo();
            info.getFormat().getDefaultFormat().setFontValue(new Font("Dialog", Font.BOLD, 11));

            for(TableDataPath path : info.getFormatInfo().getPaths()) {
               info.getFormatInfo().getFormat(path).getDefaultFormat()
                  .setFontValue(new Font("Dialog", Font.BOLD, 11));
            }

            // the title of a titled assembly, which a light-shell save stores as Dialog-BOLD-11
            if(info instanceof TitledVSAssemblyInfo) {
               info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat()
                  .setFontValue(new Font("Dialog", Font.BOLD, 11));
            }
         }

         // a stored dashboard: written and read back, as the viewer's open does
         Viewsheet base = load(xml(built));
         Viewsheet shownDark = (Viewsheet) base.clone();
         FollowPortal.stamp(shownDark, VizMark.MODERN_DARK);
         Viewsheet copy = (Viewsheet) shownDark.clone();

         assertTrue(FollowPortal.needsCanonicalLight(copy));
         FollowPortal.toCanonicalLight(copy);
         base.updateCSSFormat(null, null);
         copy.updateCSSFormat(null, null);

         List<String> want = colours(base, n);
         List<String> got = colours(copy, n);

         if(!want.equals(got)) {
            problems.add((dialog ? "Dialog " : "Roboto ") + n + " draws " + got + " but a never darkened sheet " + want);
         }

         if(FollowPortal.needsCanonicalLight(copy)) {
            problems.add(n + " still has a mark other than light");
         }
      }
      }

      assertTrue(problems.isEmpty(), problems.toString());
   }

   private static Viewsheet load(String file) throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.parseXML(inetsoft.util.Tool.parseXML(new java.io.StringReader(file)).getDocumentElement());
      return vs;
   }

   // 3a: the items of a selection list that a view run formatted under the dark mark are drawn
   // with the light ink in the canonical light copy (the defect found in the dark viewer's export)
   @Test
   void theItemsOfASelectionListAreDrawnLightInTheCanonicalExportCopy() {
      Viewsheet vs = build(SelectionListVSAssembly.class, false);
      vs.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);
      SelectionListVSAssemblyInfo info =
         (SelectionListVSAssemblyInfo) vs.getAssembly("SelectionList").getVSAssemblyInfo();
      FollowPortal.stamp(vs, VizMark.MODERN_DARK);
      String darkInk = VSObjectChromeDefaults.darkForegroundValue();
      SelectionList items = new SelectionList();
      SelectionValue item = new SelectionValue("East", "East");
      VSCompositeFormat format = new VSCompositeFormat();
      format.getDefaultFormat().setForegroundValue(darkInk, true);
      item.setFormat(format);
      items.addSelectionValue(item);
      info.setSelectionList(items);
      Viewsheet copy = (Viewsheet) vs.clone();

      FollowPortal.toCanonicalLight(copy);

      SelectionListVSAssemblyInfo drawn =
         (SelectionListVSAssemblyInfo) copy.getAssembly("SelectionList").getVSAssemblyInfo();
      SelectionValue drawnItem = drawn.getSelectionList().getSelectionValue(0);
      assertEquals(copy.getAssembly("SelectionList").getVSAssemblyInfo().getFormat().getFont(),
                   info.getFormat().getFont(), "fonts are not rewritten");
      assertNotEquals(darkInk, drawnItem.getFormat().getDefaultFormat().getForegroundValue(),
                      "the item text is not the dark ink");
      assertEquals(darkInk, item.getFormat().getDefaultFormat().getForegroundValue(),
                   "the viewer's own item is not changed");
   }

   private static List<String> colours(Viewsheet vs, String n) {
      VSAssemblyInfo info = vs.getAssembly(n).getVSAssemblyInfo();
      List<String> out = new ArrayList<>();
      out.add("<object> " + info.getFormat().getForeground() + "/" +
                 info.getFormat().getBackground() + " " + info.getFormat().getFont());

      for(TableDataPath p : info.getFormatInfo().getPaths()) {
         VSCompositeFormat f = info.getFormatInfo().getFormat(p);
         out.add(p + " " + f.getForeground() + "/" + f.getBackground() + " " + f.getFont());
      }

      Collections.sort(out);
      return out;
   }

   // 1d: Home is the state the runtime was opened in, and the open is stamped for the user
   @Test
   void theInitialStateKeepsTheStampOfTheOpen() {
      Viewsheet base = build(TextVSAssembly.class, true);
      base.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);

      for(VizMark viewing : VizMark.values()) {
         Viewsheet opened = (Viewsheet) base.clone();
         FollowPortal.stamp(opened, viewing);
         VSBookmark initial = new VSBookmark();
         initial.addBookmark(VSBookmark.INITIAL_STATE, opened, VSBookmarkInfo.PRIVATE, false,
                             true);

         Viewsheet home = initial.getBookmark(VSBookmark.INITIAL_STATE, (Viewsheet) opened.clone());

         assertEquals(viewing, home.getAssembly("Text").getVSAssemblyInfo().getVizMark());
         assertEquals(xml(opened), xml(home));
      }
   }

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

   private static String nameOf(Class<?> c) {
      return c.getSimpleName().replace("VSAssembly", "");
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

   private static String diffs(String a, String b) {
      Set<String> sb = new HashSet<>(Arrays.asList(b.split("<")));
      List<String> out = new ArrayList<>();

      for(String s : a.split("<")) {
         if(!sb.contains(s)) {
            out.add("<" + (s.length() > 300 ? s.substring(0, 300) : s));
         }
      }

      return out.isEmpty() ? "(only in the other)" : out.toString();
   }
}
