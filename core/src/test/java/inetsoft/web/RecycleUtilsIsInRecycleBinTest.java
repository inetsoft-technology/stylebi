/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84476: {@link RecycleUtils#isInRecycleBin} is true for the bin root and what is under it
 * (optionally under "My Dashboards/" or "My Dashboards/Worksheets/"), not for a name that merely
 * contains or starts with the text.
 */
@Tag("core")
class RecycleUtilsIsInRecycleBinTest {
   @Test
   void realBinPathsAreInTheBin() {
      assertTrue(RecycleUtils.isInRecycleBin("Recycle Bin"));
      assertTrue(RecycleUtils.isInRecycleBin("Recycle Bin/0f8c"));
      assertTrue(RecycleUtils.isInRecycleBin("Recycle Bin/0f8c/child"));
      assertTrue(RecycleUtils.isInRecycleBin("Recycle Bin/Auto Saved Files/x"));
      assertTrue(RecycleUtils.isInRecycleBin("My Dashboards/Recycle Bin"));
      assertTrue(RecycleUtils.isInRecycleBin("My Dashboards/Recycle Bin/0f8c"));
      assertTrue(RecycleUtils.isInRecycleBin("My Dashboards/Worksheets/Recycle Bin"));
      assertTrue(RecycleUtils.isInRecycleBin("My Dashboards/Worksheets/Recycle Bin/0f8c"));
      // global worksheet folder listing path (RepletRegistryService)
      assertTrue(RecycleUtils.isInRecycleBin("Repository/Worksheets/Recycle Bin"));
      assertTrue(RecycleUtils.isInRecycleBin("Repository/Worksheets/Recycle Bin/0f8c"));
      assertTrue(RecycleUtils.isInRecycleBin(RecycleUtils.getRecycleBinPath("a/b")));
      assertTrue(RecycleUtils.isInRecycleBin(RecycleUtils.MY_REPORT_RECYCLE));
   }

   @Test
   void namesThatOnlyContainTheTextAreNotInTheBin() {
      assertFalse(RecycleUtils.isInRecycleBin("Recycle Binders"));
      assertFalse(RecycleUtils.isInRecycleBin("Recycle Binders/vs1"));
      assertFalse(RecycleUtils.isInRecycleBin("Reports/Recycle Bin Analysis"));
      assertFalse(RecycleUtils.isInRecycleBin("f1/Q4 Recycle Bin report"));
      assertFalse(RecycleUtils.isInRecycleBin("Q4 Recycle Bin report"));
      assertFalse(RecycleUtils.isInRecycleBin("f1/Recycle Bin"));
      assertFalse(RecycleUtils.isInRecycleBin("My Dashboards/f1/Recycle Bin/x"));
      assertFalse(RecycleUtils.isInRecycleBin("My Dashboards/Recycle Binders"));
      // "Worksheets/" is a prefix only under "My Dashboards/"
      assertFalse(RecycleUtils.isInRecycleBin("Worksheets/Recycle Bin/x"));
      assertFalse(RecycleUtils.isInRecycleBin("Repository/Worksheets/Recycle Binders"));
      assertFalse(RecycleUtils.isInRecycleBin("Repository/Worksheets/f1/Recycle Bin"));
      assertFalse(RecycleUtils.isInRecycleBin("recycle bin"));
      assertFalse(RecycleUtils.isInRecycleBin(""));
      assertFalse(RecycleUtils.isInRecycleBin(null));
   }
}
