/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.web.wiz.service;

import inetsoft.web.admin.schedule.model.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83523, the editor tools refuse a Save to Disk path that is not inside a server location,
 * as the Schedule page (which cannot make one) and the simple schedule tools do.
 */
@Tag("core")
class WizScheduleEditorLocationTest {
   private static final List<ServerLocation> LOCATIONS = List.of(
      location("QA-LOC", "/tmp/qa-loc"),
      location("Windows share", "C:\\out\\reports\\"),
      location("Remote", "sftp://files.example.com/drop"));

   private static ServerLocation location(String label, String path) {
      return ServerLocation.builder().label(label).path(path).build();
   }

   private static ServerPathInfoModel file(String path) {
      return ServerPathInfoModel.builder().path(path).build();
   }

   private static ServerPathInfoModel remote(String path) {
      return ServerPathInfoModel.builder().path(path).ftp(true).build();
   }

   private static ScheduleActionModel save(ServerPathInfoModel... paths) {
      String[] formats = new String[paths.length];
      java.util.Arrays.fill(formats, "2");
      return GeneralActionModel.builder().label("a").actionType("ViewsheetAction")
         .saveToServerEnabled(true).saveFormats(formats)
         .serverFilePaths(List.of(paths)).build();
   }

   private static void check(List<ScheduleActionModel> asked, List<ScheduleActionModel> stored,
                             List<ServerLocation> locations)
      throws Exception
   {
      WizScheduleEditorOptions.requireLocationKept(
         asked, stored == null ? null : () -> stored, () -> locations);
   }

   private static void accepts(String path) {
      assertDoesNotThrow(() -> check(List.of(save(file(path))), null, LOCATIONS), path);
   }

   private static String refuses(String path) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         check(List.of(save(file(path))), null, LOCATIONS), path);
      assertTrue(e.getMessage().contains("actions[0].serverFilePaths[0].path"), e.getMessage());
      return e.getMessage();
   }

   @Test
   void aPathInsideALocationIsAccepted() {
      accepts("/tmp/qa-loc/qa/out");
      accepts("/tmp/qa-loc");
      accepts("/tmp/qa-loc/");
      accepts("/tmp/qa-loc//a");
   }

   @Test
   void aPathOutsideEveryLocationIsRefusedNamingTheFieldAndTheLocations() {
      String message = refuses("/var/tmp/outside-any-location");
      assertTrue(message.contains("\"QA-LOC\": /tmp/qa-loc"), message);
      assertTrue(message.contains("\"Windows share\""), message);
      assertTrue(java.util.regex.Pattern.compile("serverFilePaths|server location").matcher(message).find(), message);
   }

   @Test
   void aRelativePathIsRefused() {
      refuses("qa/out");
      refuses("out");
   }

   @Test
   void aPathThatLeavesTheLocationByAParentReferenceIsRefused() {
      refuses("/tmp/qa-loc/../escape");
      refuses("/tmp/qa-loc/a/..");
      refuses("/tmp/qa-loc/..\\escape");
   }

   @Test
   void aPathWithLeadingOrTrailingSpaceIsComparedAsStored() {
      // the editor route stores the path as sent, so " /tmp/qa-loc/x" is a relative path
      refuses(" /tmp/qa-loc/x");
      refuses("\t/tmp/qa-loc/x");
      refuses("/tmp/qa-loc ");
      refuses("C:\\out\\reports ");
      // a trailing space inside the folder stays inside it
      accepts("/tmp/qa-loc/x ");
      assertThrows(IllegalArgumentException.class, () -> check(
         List.of(save(remote(" sftp://files.example.com/drop/a.pdf"))), null, LOCATIONS));
      // a stored legacy path with the same space is held as it is, not trimmed to a match
      assertThrows(IllegalArgumentException.class, () -> check(
         List.of(save(file(" /var/tmp/legacy"))), List.of(save(file("/var/tmp/legacy"))),
         LOCATIONS));
   }

   @Test
   void aSiblingFolderThatOnlySharesThePrefixIsRefused() {
      refuses("/tmp/qa-loc-evil/x");
      refuses("/tmp/qa-locx");
   }

   @Test
   void aWindowsLocationTakesEitherSeparator() {
      accepts("C:\\out\\reports\\q1\\a.pdf");
      accepts("C:/out/reports/q1/a.pdf");
      accepts("C:\\out\\reports");
      refuses("C:\\out\\reports2\\a.pdf");
      refuses("C:\\out\\other\\a.pdf");
   }

   @Test
   void aRemotePathIsComparedByServerAndFolder() {
      assertDoesNotThrow(() -> check(
         List.of(save(remote("sftp://files.example.com/drop/q1/a.pdf"))), null, LOCATIONS));
      assertDoesNotThrow(() -> check(
         List.of(save(remote("sftp://u@files.example.com:22/drop/a.pdf"))), null, LOCATIONS));

      for(String path : List.of("sftp://files.example.com/other/a.pdf",
                                "sftp://evil.example.com/drop/a.pdf",
                                "sftp://files.example.com:2222/drop/a.pdf",
                                "ftp://files.example.com/drop/a.pdf",
                                "sftp://files.example.com/drop/../a.pdf"))
      {
         assertThrows(IllegalArgumentException.class, () ->
            check(List.of(save(remote(path))), null, LOCATIONS), path);
      }
   }

   @Test
   void theLoginOfARemoteLocationIsNotShownInTheRefusal() {
      List<ServerLocation> withLogin = List.of(
         location("Remote", "sftp://robot:s3cret@files.example.com/drop"));
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         check(List.of(save(file("/x"))), null, withLogin));
      assertFalse(e.getMessage().contains("s3cret"), e.getMessage());
      assertFalse(e.getMessage().contains("robot"), e.getMessage());
      assertTrue(e.getMessage().contains("sftp://files.example.com/drop"), e.getMessage());
   }

   @Test
   void aServerWithoutLocationsTakesAnyPath() {
      assertDoesNotThrow(() -> check(List.of(save(file("/var/tmp/anything"))), null, List.of()));
   }

   @Test
   void aPathTheStoredTaskAlreadyHoldsIsAccepted() {
      List<ScheduleActionModel> stored = List.of(save(file("/var/tmp/legacy")));
      assertDoesNotThrow(() ->
         check(List.of(save(file("/var/tmp/legacy"))), stored, LOCATIONS));
      // a reordered action list still holds it
      assertDoesNotThrow(() -> check(
         List.of(save(file("/tmp/qa-loc/a")), save(file("/var/tmp/legacy"))), stored,
         LOCATIONS));
   }

   @Test
   void aChangedOutsidePathOnAnUpdateIsRefused() {
      List<ScheduleActionModel> stored = List.of(save(file("/var/tmp/legacy")));
      assertThrows(IllegalArgumentException.class, () ->
         check(List.of(save(file("/var/tmp/changed"))), stored, LOCATIONS));
   }

   @Test
   void theEntryIndexNamesTheFileThatIsOutside() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         check(List.of(save(file("/tmp/qa-loc/a"), file("/var/tmp/b"))), null, LOCATIONS));
      assertTrue(e.getMessage().contains("actions[0].serverFilePaths[1].path"), e.getMessage());
   }

   @Test
   void anActionThatDoesNotSaveToDiskIsNotChecked() {
      ScheduleActionModel off = GeneralActionModel.builder().label("a")
         .actionType("ViewsheetAction").saveToServerEnabled(false)
         .saveFormats(new String[] {"2"}).serverFilePaths(List.of(file("/var/tmp/x"))).build();
      assertDoesNotThrow(() -> check(List.of(off), null, LOCATIONS));
   }

   @Test
   void onlyTheEntriesTheSaveStoresAreChecked() {
      // one format, two paths: the second is never stored
      ScheduleActionModel extra = GeneralActionModel.builder().label("a")
         .actionType("ViewsheetAction").saveToServerEnabled(true)
         .saveFormats(new String[] {"2"})
         .serverFilePaths(List.of(file("/tmp/qa-loc/a"), file("/var/tmp/x"))).build();
      assertDoesNotThrow(() -> check(List.of(extra), null, LOCATIONS));
   }

   @Test
   void aBlankPathIsLeftToTheMissingPathRefusal() {
      assertDoesNotThrow(() -> check(List.of(save(file(" "))), null, LOCATIONS));
   }

   @Test
   void theLocationsAndTheStoredTaskAreOnlyReadWhenNeeded() {
      int[] reads = {0, 0};
      List<ScheduleActionModel> noSave = List.of(GeneralActionModel.builder().label("a")
         .actionType("ViewsheetAction").build());
      assertDoesNotThrow(() -> WizScheduleEditorOptions.requireLocationKept(
         noSave, () -> {
            reads[1]++;
            return List.of();
         }, () -> {
            reads[0]++;
            return LOCATIONS;
         }));
      assertArrayEquals(new int[] {0, 0}, reads);

      assertDoesNotThrow(() -> WizScheduleEditorOptions.requireLocationKept(
         List.of(save(file("/tmp/qa-loc/a"))), () -> {
            reads[1]++;
            return List.of();
         }, () -> {
            reads[0]++;
            return LOCATIONS;
         }));
      assertArrayEquals(new int[] {1, 0}, reads);
   }
}
