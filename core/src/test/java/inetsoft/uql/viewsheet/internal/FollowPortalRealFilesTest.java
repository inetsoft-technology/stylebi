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

import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetContent;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.*;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.viewsheet.controller.TouchAssetService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Point;
import java.io.*;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85300: the file a Follow dashboard is saved as from a dark shell Composer session equals
 * the file a light shell session saves. The fixtures are real files saved by the Composer from a
 * light shell (a table and a selection list; and a large dashboard with charts, tables and
 * selections). The dark session stamps the loaded sheet the way the interactive open does, then
 * every write path is compared with what the light session writes for the same steps.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FollowPortalRealFilesTest {
   private static final String PLAIN = "follow-plain-light.xml";
   private static final String LARGE = "follow-case1-light.xml.gz";
   private static final AtomicInteger SEQ = new AtomicInteger();

   @Autowired AnalyticRepository analytic;
   private Principal oldPrincipal;
   private Principal admin;

   @BeforeEach
   void setUp() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      oldPrincipal = ThreadContext.getPrincipal();
      admin = SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false);
      ThreadContext.setPrincipal(admin);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
   }

   @ParameterizedTest
   @ValueSource(strings = { PLAIN, LARGE })
   void anUneditedDarkSessionWritesTheLightFile(String file) throws Exception {
      String light = xml(load(file));
      Viewsheet dark = stamped(file);

      assertEquals(VizMark.MODERN_DARK, dark.getVSAssemblyInfo().getVizMark());
      same(file, light, xml(VSUtil.forDesignPersist(dark)));
      assertEquals(VizMark.MODERN_DARK, dark.getVSAssemblyInfo().getVizMark(),
                   "the live copy stays dark");
   }

   @ParameterizedTest
   @ValueSource(strings = { PLAIN, LARGE })
   void theOpenFlowCopyingTheSheetFormatIntoTheAssembliesAfterTheStampIsNotAnEdit(String file)
      throws Exception
   {
      // the open flow (CoreLifecycleService) calls Viewsheet.updateCSSFormat after the stamp; it
      // copies the root format into every assembly, so the dark session holds dark values in
      // places the stamp itself did not write
      Viewsheet lightSession = load(file);
      lightSession.updateCSSFormat(null, null);
      Viewsheet dark = stamped(file);
      dark.updateCSSFormat(null, null);

      String written = xml(VSUtil.forDesignPersist(dark));
      assertFalse(written.contains("#1c1b1f"), "a dark page background reached the stored file");
      // the order of the css attributes of the root format is not stable between two sessions
      assertEquals(lines(xml(lightSession)), lines(written));
   }

   @ParameterizedTest
   @ValueSource(strings = { PLAIN, LARGE })
   void aSheetThatChangedAtRuntimeButNotInLookIsStillWrittenAsTheLightFile(String file)
      throws Exception
   {
      // anything that makes the runtime sheet differ from the stamped one, as the first refresh of
      // a session does; the write must not depend on the two being equal
      Viewsheet lightSession = load(file);
      lightSession.getViewsheetInfo().setDescription("changed at runtime");
      Viewsheet dark = stamped(file);
      dark.getViewsheetInfo().setDescription("changed at runtime");

      same(file, xml(lightSession), xml(VSUtil.forDesignPersist(dark)));
   }

   @ParameterizedTest
   @ValueSource(strings = { PLAIN, LARGE })
   void anEditedDarkSessionWritesWhatTheLightSessionWrites(String file) throws Exception {
      Viewsheet lightSession = load(file);
      edit(lightSession);
      Viewsheet dark = stamped(file);
      edit(dark);

      same(file, xml(lightSession), xml(VSUtil.forDesignPersist(dark)));
   }

   @ParameterizedTest
   @ValueSource(strings = { PLAIN, LARGE })
   void saveAndSaveAsStoreTheLightFile(String file) throws Exception {
      AssetRepository rep = analytic.unwrap(AssetRepository.class);
      Viewsheet lightSession = load(file);
      edit(lightSession);
      Viewsheet dark = stamped(file);
      edit(dark);
      AssetEntry lightEntry = entry();
      AssetEntry darkEntry = entry();
      AssetEntry saveAsEntry = entry();

      rep.setSheet(lightEntry, lightSession, admin, true);
      rep.setSheet(darkEntry, dark, admin, true);
      // Save As writes the same live sheet again under a new name
      rep.setSheet(saveAsEntry, dark, admin, true);

      String expected = xml((Viewsheet) rep.getSheet(lightEntry, admin, false, AssetContent.ALL));
      same(file, expected,
           xml((Viewsheet) rep.getSheet(darkEntry, admin, false, AssetContent.ALL)));
      same(file, expected,
           xml((Viewsheet) rep.getSheet(saveAsEntry, admin, false, AssetContent.ALL)));
      assertEquals(VizMark.MODERN_DARK, dark.getVSAssemblyInfo().getVizMark());
   }

   @ParameterizedTest
   @ValueSource(strings = { PLAIN, LARGE })
   void autoSaveStoresTheLightFile(String file) throws Exception {
      Viewsheet lightSession = load(file);
      edit(lightSession);
      Viewsheet dark = stamped(file);
      edit(dark);

      same(file, canon(autosave(lightSession)), canon(autosave(dark)));
      assertEquals(VizMark.MODERN_DARK, dark.getVSAssemblyInfo().getVizMark());
   }

   @Test
   void anExistingChartAndATableResizedInTheDarkSessionAreWrittenAsTheLightSessionWritesThem()
      throws Exception
   {
      Viewsheet lightSession = load(LARGE);
      resizeCharts(lightSession);
      Viewsheet dark = stamped(LARGE);
      resizeCharts(dark);

      same(LARGE, xml(lightSession), xml(VSUtil.forDesignPersist(dark)));
   }

   private static void resizeCharts(Viewsheet vs) {
      int n = 0;

      for(Object o : vs.getAssemblies(false)) {
         if(o instanceof ChartVSAssembly || o instanceof TableVSAssembly) {
            VSAssembly assembly = (VSAssembly) o;
            java.awt.Dimension size = assembly.getPixelSize();
            assembly.setPixelSize(new java.awt.Dimension(size.width + 20, size.height + 10));
            n++;
         }
      }

      assertTrue(n > 0);
   }

   /** The edits of the verifier's session: a corner radius, a move and a new Text object. */
   private static void edit(Viewsheet vs) {
      for(Object o : vs.getAssemblies(false)) {
         VSAssembly assembly = (VSAssembly) o;
         VSAssemblyInfo info = assembly.getVSAssemblyInfo();

         if(info.getFormat() != null) {
            info.getFormat().getUserDefinedFormat().setRoundCornerValue(5);
            Point at = info.getPixelOffset();
            assembly.setPixelOffset(new Point(at.x + 7, at.y + 5));
            break;
         }
      }

      TextVSAssembly text = new TextVSAssembly(vs, "NewText");
      text.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(text);
   }

   /** What the interactive open of a Composer in a dark shell hands the author. */
   private Viewsheet stamped(String file) throws Exception {
      Viewsheet vs = load(file);
      FollowPortal.stamp(vs, VizMark.MODERN_DARK, true);
      return vs;
   }

   private Viewsheet load(String file) throws Exception {
      String text;

      try(InputStream in = file.endsWith(".gz") ?
         new GZIPInputStream(getClass().getResourceAsStream(file)) :
         getClass().getResourceAsStream(file))
      {
         text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }

      Viewsheet vs = new Viewsheet();
      vs.parseXML(Tool.parseXML(new StringReader(text)).getDocumentElement());
      assertTrue(vs.getViewsheetInfo().isVizThemeFollow());
      return vs;
   }

   private AssetEntry entry() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                            "f85300r" + SEQ.incrementAndGet(), null);
   }

   private String autosave(Viewsheet vs) throws Exception {
      AssetEntry entry = entry();
      RuntimeViewsheet rs = mock(RuntimeViewsheet.class);
      when(rs.getEntry()).thenReturn(entry);
      when(rs.getLastAccessed()).thenReturn(System.currentTimeMillis() + 60_000L);
      when(rs.getViewsheetSandbox()).thenReturn(Optional.empty());

      TouchAssetService service = mock(TouchAssetService.class, CALLS_REAL_METHODS);
      Method write = TouchAssetService.class.getDeclaredMethod(
         "writeAutosaveFile", RuntimeSheet.class, XMLSerializable.class, Principal.class);
      write.setAccessible(true);
      write.invoke(service, rs, vs, admin);

      return new String(AutoSaveUtils.getInputStream(entry, admin).readAllBytes(),
                        StandardCharsets.UTF_8);
   }

   /**
    * Equal files. The large dashboard writes some collections in hash order (a selection's values,
    * the toolbar action order, a chart's palette entries), which differs between two writes of the
    * same sheet, so its lines are compared as a sorted list; the small one byte for byte.
    */
   private static void same(String file, String expected, String actual) {
      if(file.equals(PLAIN)) {
         assertEquals(expected, actual);
         return;
      }

      java.util.List<String> e = lines(expected);
      java.util.List<String> a = lines(actual);
      java.util.List<String> onlyExpected = new java.util.ArrayList<>(e);
      java.util.List<String> onlyActual = new java.util.ArrayList<>(a);
      a.forEach(onlyExpected::remove);
      e.forEach(onlyActual::remove);
      assertTrue(onlyExpected.isEmpty() && onlyActual.isEmpty(),
                 "only in the light session: " + shorten(onlyExpected) +
                 "\nonly in the dark session: " + shorten(onlyActual));
   }

   private static String shorten(java.util.List<String> list) {
      StringBuilder buf = new StringBuilder();

      for(String line : list.subList(0, Math.min(8, list.size()))) {
         buf.append("\n  ").append(line, 0, Math.min(300, line.length()));
      }

      return list.size() + buf.toString();
   }

   private static java.util.List<String> lines(String xml) {
      java.util.List<String> list = new java.util.ArrayList<>(
         java.util.Arrays.asList(xml.replace("><", ">\n<").split("\n")));
      java.util.Collections.sort(list);
      return list;
   }

   // the entry name and the save time are not part of the comparison
   private static String canon(String xml) {
      return xml.replaceAll("f85300r\\d+", "ENTRY").replaceAll(" modified=\"\\d*\"", "");
   }

   private static String xml(Viewsheet vs) {
      StringWriter buf = new StringWriter();
      PrintWriter w = new PrintWriter(buf);
      vs.writeXML(w);
      w.flush();
      return canon(buf.toString());
   }
}
