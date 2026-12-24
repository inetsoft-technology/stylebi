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
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.*;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.viewsheet.controller.TouchAssetService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.*;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85300: a Follow dashboard opened in a dark shell Composer is stamped dark for the author;
 * the auto-save write must still store the light-shell file.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FollowPortalAutosaveTest {
   private static final AtomicInteger SEQ = new AtomicInteger();
   private Principal oldPrincipal;
   private Principal admin;

   @BeforeEach
   void setUp() {
      oldPrincipal = ThreadContext.getPrincipal();
      admin = SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false);
      ThreadContext.setPrincipal(admin);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setPrincipal(oldPrincipal);
   }

   @Test
   void autosaveOfAStampedFollowDashboardStoresTheLightFile() throws Exception {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      String saved;

      try(InputStream in = getClass().getResourceAsStream("follow-table.xml")) {
         saved = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }

      Element root = Tool.parseXML(new StringReader(saved)).getDocumentElement();
      Viewsheet vs = new Viewsheet();
      vs.parseXML((Element) root.getElementsByTagName("assembly").item(0));
      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);
      vs.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);

      Viewsheet light = load(xml(vs));
      Viewsheet dark = load(xml(vs));
      FollowPortal.stamp(dark, VizMark.MODERN_DARK, true);
      assertEquals(VizMark.MODERN_DARK, dark.getVSAssemblyInfo().getVizMark());

      String fromLight = autosave(light);
      String fromDark = autosave(dark);

      assertTrue(fromDark.contains("modern-light"));
      assertFalse(fromDark.contains("modern-dark"));
      assertEquals(canon(fromLight), canon(fromDark));
      assertEquals(VizMark.MODERN_DARK, dark.getVSAssemblyInfo().getVizMark(),
                   "the live copy stays dark");
   }

   private String autosave(Viewsheet vs) throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "f85300a" + SEQ.incrementAndGet(), null);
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

   private static String canon(String xml) {
      // the entry name and the order of the property map are not part of the comparison
      String s = xml.replaceAll("<!\\[CDATA\\[[A-Za-z_^ ]*Toolbar:fixed\\]\\]>", "<TB/>")
         .replaceAll("f85300a\\d+", "ENTRY");
      return java.util.Arrays.stream(s.split("<property>")).sorted()
         .collect(java.util.stream.Collectors.joining("<property>"));
   }

   private static Viewsheet load(String file) throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.parseXML(Tool.parseXML(new StringReader(file)).getDocumentElement());
      return vs;
   }

   private static String xml(Viewsheet vs) {
      StringWriter buf = new StringWriter();
      PrintWriter w = new PrintWriter(buf);
      vs.writeXML(w);
      w.flush();
      return buf.toString();
   }
}
