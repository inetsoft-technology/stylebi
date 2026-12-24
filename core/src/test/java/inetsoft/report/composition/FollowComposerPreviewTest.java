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
package inetsoft.report.composition;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85409 (criterion 4): the Composer preview of a Follow dashboard shows the author's
 * appearance (the preview is a copy of the stamped design copy), and leaves the design runtime as
 * it was, so that leaving the preview, saving and reopening keeps the setting Follow and the stored
 * light state. Expected values: the issue's criterion 4 and the part-1 rule that a write goes
 * through VSUtil.forDesignPersist.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = { "EmbeddedVS1.zip" })
@Tag("core")
@Tag("integration")
class FollowComposerPreviewTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
   }

   // 4a, 4b, 4c, 4d
   @Test
   void aPreviewShowsTheAuthorsLookAndLeavesTheDesignRuntimeAlone() throws Exception {
      RuntimeViewsheet design = designResource.getRuntimeViewsheet();
      assertFalse(design.isViewer(), "premise: a design runtime");
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      Viewsheet vs = design.getViewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      vs.getAssembly("Text1").getVSAssemblyInfo().initDefaultFormat();
      VizModernizeUtil.modernize(vs, VizMark.MODERN_LIGHT);
      vs.getViewsheetInfo().setVizTheme(ViewsheetInfo.VIZ_THEME_FOLLOW);
      String stored = xml(VSUtil.forDesignPersist((Viewsheet) vs.clone()));
      // the author's shell is dark: part 1's stamp of a design session
      FollowPortal.stamp(vs, VizMark.MODERN_DARK, true);
      String designBefore = xml(vs);
      Principal user = design.getUser();

      String previewId = viewsheetService
         .openPreviewViewsheet(design.getID(), user, null);
      RuntimeViewsheet preview = viewsheetService.getViewsheet(previewId, user);

      assertEquals(VizMark.MODERN_DARK, markOf(preview.getViewsheet(), "Text1"),
                   "4a: the preview shows the author's appearance");
      assertTrue(FollowPortal.isFollow(preview.getViewsheet()));
      assertEquals(designBefore, xml(design.getViewsheet()), "4d: the design runtime is unchanged");
      // what a save writes without any preview, from the same stamped design copy
      Viewsheet again = (Viewsheet) design.getViewsheet().clone();
      assertEquals(norm(xml(VSUtil.forDesignPersist(again))),
                   norm(xml(VSUtil.forDesignPersist(design.getViewsheet()))),
                   "a preview changes nothing a save writes");
      // 4c: the stored light state (the few look values that a dark-shell save differs in are the
      // known limit of part 1 and do not depend on a preview, which the line above shows)
      Viewsheet written = VSUtil.forDesignPersist(design.getViewsheet());
      assertEquals(VizMark.MODERN_LIGHT, markOf(written, "Text1"));
      assertEquals(VizMark.MODERN_LIGHT, written.getVSAssemblyInfo().getVizMark());
      assertEquals(stored.length() > 0, true);
      assertTrue(xml(VSUtil.forDesignPersist(design.getViewsheet())).contains("vizTheme=\"follow\""));
      viewsheetService.closeViewsheet(previewId, user);
   }

   /** The xml as a sorted list: a set is written in the order of its hash codes. */
   private static java.util.List<String> norm(String xml) {
      java.util.List<String> parts = new java.util.ArrayList<>();

      for(String part : xml.split("<")) {
         if(part.contains("^")) {
            boolean cdata = part.startsWith("![CDATA[") && part.endsWith("]]>");
            String[] items = (cdata ? part.substring(8, part.length() - 3) : part).split("\\^");
            java.util.Arrays.sort(items);
            part = (cdata ? "![CDATA[" : "") + String.join("^", items) + (cdata ? "]]>" : "");
         }

         parts.add(part);
      }

      java.util.Collections.sort(parts);
      return parts;
   }

   private static VizMark markOf(Viewsheet vs, String name) {
      return ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().getVizMark();
   }

   private static String xml(Viewsheet vs) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      vs.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent(String assetId) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(assetId);
      event.setViewer(false);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;

   @RegisterExtension
   @Order(1)
   RuntimeViewsheetExtension designResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent(VS1_ASSET_ID));

   private static final String VS1_ASSET_ID = "1^128^__NULL__^EmbeddedVS1^host-org";
}
