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
package inetsoft.uql.serverfile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83571: upper-case extensions (SUMMARY.XLSX, FEB.CSV) must be handled like lower-case ones.
 */
class ServerFileUtilExtensionTest {
   @Test
   void upperCaseExtensionsAreRecognized() {
      assertTrue(ServerFileUtil.isExcel("C:/data/SUMMARY.XLSX"));
      assertTrue(ServerFileUtil.isExcel("C:/data/old.XLS"));
      assertTrue(ServerFileUtil.isText("C:/data/FEB.CSV"));
      assertTrue(ServerFileUtil.isText("C:/data/notes.Txt"));
      assertFalse(ServerFileUtil.isText("C:/data/SUMMARY.XLSX"));
      assertEquals(ServerFileUtil.FileType.EXCEL,
                   ServerFileUtil.getFileType(new File("SUMMARY.XLSX")));
      assertEquals(ServerFileUtil.FileType.TEXT, ServerFileUtil.getFileType(new File("FEB.CSV")));
   }

   @Test
   void folderListingIncludesUpperCaseFiles() throws IOException {
      Files.writeString(temp.resolve("jan.csv"), "a,b\n1,2\n");
      Files.writeString(temp.resolve("FEB.CSV"), "a,b\n3,4\n");

      List<File> files = ServerFileUtil.getFileList(temp.toFile(), ServerFileUtil.FileType.TEXT);

      assertEquals(2, files.size());
   }

   @TempDir
   Path temp;
}
