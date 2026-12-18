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
package inetsoft.uql.asset;

import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.WorksheetService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("core")
class SheetBaselineOpenElsewhereTest {
   private final Principal user = mock(Principal.class);
   private final AssetEntry entry = new AssetEntry(
      AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "dash", null);
   private final WorksheetService service = mock(WorksheetService.class);

   private RuntimeSheet sheet(AssetEntry e, boolean preview, boolean timeout, boolean beating) {
      RuntimeSheet rs = mock(RuntimeSheet.class);
      when(rs.getEntry()).thenReturn(e);
      when(rs.isPreview()).thenReturn(preview);
      when(rs.isTimeout()).thenReturn(timeout);
      when(rs.isBeating(anyLong())).thenReturn(beating);
      return rs;
   }

   private boolean check(RuntimeSheet... sheets) {
      when(service.getRuntimeSheets(user)).thenReturn(sheets);
      return SheetBaseline.isOpenElsewhere(service, entry, user);
   }

   @Test
   void liveRuntimeOfTheSameSheetCounts() {
      assertTrue(check(sheet(entry, false, false, true)));
   }

   @Test
   void otherSheetDoesNotCount() {
      AssetEntry other = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "other", null);
      assertFalse(check(sheet(other, false, false, true)));
   }

   @Test
   void previewTimedOutAndQuietRuntimesDoNotCount() {
      assertFalse(check(sheet(entry, true, false, true), sheet(entry, false, true, true),
                        sheet(entry, false, false, false)));
   }

   @Test
   void viewerRuntimeDoesNotCount() {
      RuntimeSheet viewer = sheet(entry, false, false, true);
      when(viewer.isRuntime()).thenReturn(true);
      assertFalse(check(viewer));
   }

   @Test
   void noUserOrNothingOpenIsFalse() {
      assertFalse(check());
      assertFalse(SheetBaseline.isOpenElsewhere(service, entry, null));
   }
}
