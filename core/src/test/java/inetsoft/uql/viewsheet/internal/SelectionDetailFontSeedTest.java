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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.report.TableDataPath;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Font;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The detail cell's default font: 11pt on a modern selection, 10pt on a classic one, and only a
 * stored stock-size default is ever replaced.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SelectionDetailFontSeedTest {
   private static final TableDataPath DETAIL = new TableDataPath(-1, TableDataPath.DETAIL);

   @Test
   void modernSeedsEleven() {
      SelectionListVSAssemblyInfo info = list();
      info.seedChromeDefaults(VizContext.of(VizMark.MODERN_LIGHT));
      assertEquals(11, defaultFont(info).getSize());
   }

   @Test
   void legacyAndRevertGiveTen() {
      SelectionListVSAssemblyInfo info = list();
      info.seedChromeDefaults(VizContext.of(VizMark.MODERN_LIGHT));
      info.seedChromeDefaults(VizContext.ofTransition(null, null));
      assertEquals(10, defaultFont(info).getSize());
   }

   @Test
   void aStoredOtherDefaultSizeIsKept() {
      SelectionListVSAssemblyInfo info = list();
      Font f = VSAssemblyInfo.getDefaultFont(Font.PLAIN, 14);
      format(info).getDefaultFormat().setFontValue(f);

      info.seedChromeDefaults(VizContext.of(VizMark.MODERN_LIGHT));
      assertEquals(f, defaultFont(info));
      info.seedChromeDefaults(VizContext.ofTransition(null, null));
      assertEquals(f, defaultFont(info));
   }

   @Test
   void aUserFormatFontIsKept() {
      SelectionListVSAssemblyInfo info = list();
      Font f = VSAssemblyInfo.getDefaultFont(Font.BOLD, 16);
      format(info).getUserDefinedFormat().setFontValue(f);

      info.seedChromeDefaults(VizContext.of(VizMark.MODERN_LIGHT));
      assertEquals(f, format(info).getUserDefinedFormat().getFontValue());
      assertEquals(11, defaultFont(info).getSize());
   }

   @Test
   void theTreeLeafAndGroupRowsFollow() {
      SelectionTreeVSAssemblyInfo info = new SelectionTreeVSAssemblyInfo();
      info.initDefaultFormat();
      info.seedChromeDefaults(VizContext.of(VizMark.MODERN_LIGHT));
      assertEquals(11, defaultFont(info).getSize());
      assertEquals(11, info.getFormatInfo()
         .getFormat(new TableDataPath(0, TableDataPath.GROUP_HEADER))
         .getDefaultFormat().getFontValue().getSize());

      info.seedChromeDefaults(VizContext.ofTransition(null, null));
      assertEquals(10, defaultFont(info).getSize());
      assertEquals(10, info.getFormatInfo()
         .getFormat(new TableDataPath(0, TableDataPath.GROUP_HEADER))
         .getDefaultFormat().getFontValue().getSize());
   }

   private static SelectionListVSAssemblyInfo list() {
      SelectionListVSAssemblyInfo info = new SelectionListVSAssemblyInfo();
      info.initDefaultFormat();
      return info;
   }

   private static VSCompositeFormat format(SelectionBaseVSAssemblyInfo info) {
      return info.getFormatInfo().getFormat(DETAIL);
   }

   private static Font defaultFont(SelectionBaseVSAssemblyInfo info) {
      return format(info).getDefaultFormat().getFontValue();
   }
}
