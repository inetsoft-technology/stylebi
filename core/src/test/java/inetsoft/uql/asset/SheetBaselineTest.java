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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * The marker of the stored version a composer tab loaded, see {@link SheetBaseline}.
 */
@Tag("core")
class SheetBaselineTest {
   private static final String ENTRY_ID = "1^128^__NULL__^Folder/Sheet^host-org";

   @AfterEach
   void tearDown() {
      SheetBaseline.clear();
   }

   @Test
   void sheetNeverSavedByAUserHasNoBaseline() {
      AbstractSheet sheet = mock(AbstractSheet.class);
      when(sheet.getLastModified()).thenReturn(1000L);
      when(sheet.getLastModifiedBy()).thenReturn(null);

      assertNull(SheetBaseline.of(sheet));
      assertNull(SheetBaseline.of((AbstractSheet) null));
   }

   @Test
   void sheetsWithTheSameStampAreEqualAndOthersAreNot() {
      SheetBaseline a = SheetBaseline.of(sheet(1000L, "alice"));

      assertEquals(a, SheetBaseline.of(sheet(1000L, "alice")));
      assertNotEquals(a, SheetBaseline.of(sheet(1001L, "alice")));
      assertNotEquals(a, SheetBaseline.of(sheet(1000L, "bob")));
   }

   /**
    * A viewsheet writes the user name byte encoded and reads it back as it is, a worksheet and
    * the entry hold it plain. The three must give the same baseline, or a tab would see a
    * conflict with its own save.
    */
   @Test
   void encodedAndPlainUserNamesGiveTheSameBaseline() {
      String plain = "O'Brien测";
      String encoded = inetsoft.util.Tool.byteEncode(plain);
      assertNotEquals(plain, encoded);

      SheetBaseline fromViewsheet = SheetBaseline.of(sheet(1000L, encoded));
      SheetBaseline fromWorksheet = SheetBaseline.of(sheet(1000L, plain));

      assertEquals(fromViewsheet, fromWorksheet);
      assertEquals(plain, fromViewsheet.getModifiedBy());
      assertEquals(plain, fromWorksheet.getModifiedBy());
   }

   @Test
   void encodedBaselineRoundTripsThroughTheRuntimeSheetProperty() {
      SheetBaseline baseline = SheetBaseline.of(sheet(1234L, "O'Brien"));

      assertEquals(baseline, SheetBaseline.decode(baseline.encode()));
      assertEquals(new Date(1234L), baseline.getModified());
   }

   @Test
   void invalidPropertyValuesDecodeToNull() {
      assertNull(SheetBaseline.decode(null));
      assertNull(SheetBaseline.decode(12L));
      assertNull(SheetBaseline.decode(""));
      assertNull(SheetBaseline.decode("|alice"));
      assertNull(SheetBaseline.decode("1000|"));
      assertNull(SheetBaseline.decode("abc|alice"));
   }

   @Test
   void expectationIsOnlyForTheSheetOfTheRuntimeSheetAndEndsWithClear() {
      Map<String, Object> props = new HashMap<>();
      RuntimeSheet rs = runtimeSheet(props);
      SheetBaseline.record(rs, sheet(1000L, "alice"));

      SheetBaseline.expect(rs, false);

      assertEquals(SheetBaseline.of(sheet(1000L, "alice")), SheetBaseline.expected(ENTRY_ID));
      assertNull(SheetBaseline.expected("1^128^__NULL__^Folder/Other^host-org"));

      SheetBaseline.clear();
      assertNull(SheetBaseline.expected(ENTRY_ID));
   }

   @Test
   void noExpectationWhenOverwritingOrWithoutBaseline() {
      Map<String, Object> props = new HashMap<>();
      RuntimeSheet rs = runtimeSheet(props);

      // never recorded: a new sheet
      SheetBaseline.expect(rs, false);
      assertNull(SheetBaseline.expected(ENTRY_ID));

      SheetBaseline.record(rs, sheet(1000L, "alice"));
      SheetBaseline.expect(rs, true);
      assertNull(SheetBaseline.expected(ENTRY_ID));
   }

   @Test
   void expectReplacesTheExpectationOfAnEarlierSave() {
      Map<String, Object> props = new HashMap<>();
      RuntimeSheet rs = runtimeSheet(props);
      SheetBaseline.record(rs, sheet(1000L, "alice"));
      SheetBaseline.expect(rs, false);

      // the next save of the same thread chose to overwrite
      SheetBaseline.expect(rs, true);

      assertNull(SheetBaseline.expected(ENTRY_ID));
   }

   @Test
   void refreshTakesTheStampTheSaveWroteIntoTheEntry() {
      Map<String, Object> props = new HashMap<>();
      RuntimeSheet rs = runtimeSheet(props);
      SheetBaseline.record(rs, sheet(1000L, "alice"));

      AssetEntry saved = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "Folder/Sheet", null);
      saved.setModifiedDate(new Date(2000L));
      saved.setModifiedUsername("bob");
      SheetBaseline.refresh(rs, saved);
      SheetBaseline.expect(rs, false);

      assertEquals(SheetBaseline.of(sheet(2000L, "bob")), SheetBaseline.expected(ENTRY_ID));
   }

   @Test
   void refreshWithoutAStampDropsTheBaseline() {
      Map<String, Object> props = new HashMap<>();
      RuntimeSheet rs = runtimeSheet(props);
      SheetBaseline.record(rs, sheet(1000L, "alice"));

      // an import does not stamp the entry
      SheetBaseline.refresh(rs, new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "Folder/Sheet", null));
      SheetBaseline.expect(rs, false);

      assertNull(SheetBaseline.expected(ENTRY_ID));
   }

   private static AbstractSheet sheet(long modified, String modifiedBy) {
      AbstractSheet sheet = mock(AbstractSheet.class);
      when(sheet.getLastModified()).thenReturn(modified);
      when(sheet.getLastModifiedBy()).thenReturn(modifiedBy);
      return sheet;
   }

   private static RuntimeSheet runtimeSheet(Map<String, Object> props) {
      RuntimeSheet rs = mock(RuntimeSheet.class);
      AssetEntry entry = mock(AssetEntry.class);
      when(entry.toIdentifier()).thenReturn(ENTRY_ID);
      when(rs.getEntry()).thenReturn(entry);
      doAnswer(inv -> {
         String key = inv.getArgument(0);
         Object value = inv.getArgument(1);

         if(value == null) {
            props.remove(key);
         }
         else {
            props.put(key, value);
         }

         return null;
      }).when(rs).setProperty(anyString(), any());
      when(rs.getProperty(anyString())).thenAnswer(inv -> props.get((String) inv.getArgument(0)));
      return rs;
   }
}
