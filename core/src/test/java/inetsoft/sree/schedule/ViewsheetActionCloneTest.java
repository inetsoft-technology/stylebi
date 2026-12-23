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
package inetsoft.sree.schedule;

import inetsoft.report.io.csv.CSVConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * A copy of an action has its own email settings: changing the recipients, subject or password
 * of the copy leaves the original, which for a task already stored is the cached task's action,
 * as it was.
 */
@Tag("core")
class ViewsheetActionCloneTest {
   @Test
   void aCopyDoesNotShareItsEmailSettingsWithTheOriginal() {
      ViewsheetAction original = new ViewsheetAction();
      original.setEmails("a@x.com");
      original.setSubject("Old subject");
      original.setCompressFile(true);
      original.setPassword("p1");

      ViewsheetAction copy = (ViewsheetAction) original.clone();
      copy.setEmails("b@x.com");
      copy.setSubject("New subject");
      copy.setCompressFile(false);
      copy.setPassword("p2");

      assertEquals("a@x.com", original.getEmails());
      assertEquals("Old subject", original.getSubject());
      assertEquals(true, original.isCompressFile());
      assertEquals("p1", original.getPassword());
      assertEquals("b@x.com", copy.getEmails());
      assertEquals("p2", copy.getPassword());
   }

   @Test
   void aCopyDoesNotShareItsCsvSettingsWithTheOriginal() {
      ViewsheetAction original = new ViewsheetAction();
      original.setEmailCSVConfig(new CSVConfig(";", "'", true, false));

      ViewsheetAction copy = (ViewsheetAction) original.clone();
      copy.getEmailCSVConfig().setDelimiter("|");
      copy.getEmailCSVConfig().setKeepHeader(false);

      assertEquals(";", original.getEmailCSVConfig().getDelimiter());
      assertEquals(true, original.getEmailCSVConfig().isKeepHeader());
      assertEquals("|", copy.getEmailCSVConfig().getDelimiter());
   }

   // Feature #85033
   @Test
   void aCopyKeepsTheLightExportAndIsIndependent() {
      ViewsheetAction original = new ViewsheetAction();
      original.setEmailLightExport(true);

      ViewsheetAction copy = (ViewsheetAction) original.clone();

      assertEquals(true, copy.isEmailLightExport());
      assertEquals(original, copy);
      copy.setEmailLightExport(false);
      assertEquals(true, original.isEmailLightExport());
      assertNotEquals(original, copy, "a change of only this option is a change");
   }

   @Test
   void aCopyStartsWithEverythingTheOriginalHas() {
      ViewsheetAction original = new ViewsheetAction();
      original.setEmails("a@x.com");
      original.setCCAddresses("c@x.com");
      original.setMessage("Hello");
      original.setFileFormat("PDF");
      original.setAttachmentName("report");

      ViewsheetAction copy = (ViewsheetAction) original.clone();

      assertEquals("a@x.com", copy.getEmails());
      assertEquals("c@x.com", copy.getCCAddresses());
      assertEquals("Hello", copy.getMessage());
      assertEquals("PDF", copy.getFileFormat());
      assertEquals("report", copy.getAttachmentName());
   }
}
