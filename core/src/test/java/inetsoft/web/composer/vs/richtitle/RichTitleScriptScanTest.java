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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleScriptScanTest {
   private static boolean sets(String script) {
      return RichTitleScriptScan.setsTitle(script, "Chart1");
   }

   @Test
   void titleAssignmentsAreFound() {
      assertTrue(sets("title = \"x\""));
      assertTrue(sets("title=\"x\""));
      assertTrue(sets("this.title = 'x'"));
      assertTrue(sets("Chart1.title = \"x\""));
      assertTrue(sets("if(a) { title = title + \" (YTD)\"; }"));
      assertTrue(sets("title += \"x\""));
   }

   @Test
   void everythingElseIsNot() {
      assertFalse(sets("title == \"x\""));
      assertFalse(sets("title === \"x\""));
      assertFalse(sets("var title = 1"));
      assertFalse(sets("let title = 1"));
      assertFalse(sets("const title = 1"));
      assertFalse(sets("xAxis.title = \"x\""));
      assertFalse(sets("Chart2.title = \"x\""));
      assertFalse(sets("// title = \"x\""));
      assertFalse(sets("/* title = \"x\" */"));
      assertFalse(sets("\"title = x\""));
      assertFalse(sets("subtitle = \"x\""));
      assertFalse(sets("title.text = 1"));
      assertFalse(sets(null));
      assertFalse(sets("  "));
   }

   @Test
   void aScriptAfterACommentStillCounts() {
      assertTrue(sets("// note\ntitle = 'x'"));
      assertTrue(sets("/* a */ title = 'x'"));
   }

   @Test
   void aDisabledScriptSetsNothing() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setScript("title = 'x'");
      info.setScriptEnabled(false);
      assertFalse(RichTitleScriptScan.setsTitle(info));
      info.setScriptEnabled(true);
      assertTrue(RichTitleScriptScan.setsTitle(info));
      info.setScript(" ");
      assertFalse(RichTitleScriptScan.setsTitle(info));
   }
}
