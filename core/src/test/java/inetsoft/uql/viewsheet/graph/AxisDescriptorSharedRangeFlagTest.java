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
package inetsoft.uql.viewsheet.graph;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shared range's author flag: derived from the range when a file predates it, written only
 * when the derivation would read it wrong.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AxisDescriptorSharedRangeFlagTest {
   @Test
   void anOldFilesRangeOffIsTheAuthors() throws Exception {
      AxisDescriptor d = new AxisDescriptor();
      d.setSharedRange(false);

      AxisDescriptor loaded = parse(oldFile(d));

      assertFalse(loaded.isSharedRange());
      assertTrue(loaded.isUserSharedRange(), "no classic creation wrote a range off");
   }

   @Test
   void anOldFilesSharedRangeIsNoOpinion() throws Exception {
      AxisDescriptor loaded = parse(oldFile(new AxisDescriptor()));

      assertTrue(loaded.isSharedRange());
      assertFalse(loaded.isUserSharedRange());
   }

   @Test
   void aPresentFlagIsReadAsItIs() throws Exception {
      AxisDescriptor seeded = parse("<axisDescriptor shared=\"false\" userSharedRange=\"false\"/>");
      assertFalse(seeded.isSharedRange());
      assertFalse(seeded.isUserSharedRange(), "a stored false beats the derivation");

      AxisDescriptor authored = parse("<axisDescriptor shared=\"true\" userSharedRange=\"true\"/>");
      assertTrue(authored.isSharedRange());
      assertTrue(authored.isUserSharedRange(), "a stored true beats the derivation");
   }

   @Test
   void anUneditedOldFileWritesWhatItAlwaysWrote() throws Exception {
      assertFalse(xml(new AxisDescriptor()).contains("userSharedRange"),
                  "an unedited classic descriptor writes no flag");

      for(boolean shared : new boolean[] { true, false }) {
         AxisDescriptor d = new AxisDescriptor();
         d.setSharedRange(shared);
         String old = oldFile(d);

         String rewritten = xml(parse(old));

         assertFalse(rewritten.contains("userSharedRange"), "shared " + shared + ": " + rewritten);
         assertEquals(old, rewritten, "shared " + shared);
      }
   }

   @Test
   void aSeededRangeOffKeepsItsFlagThroughASave() throws Exception {
      AxisDescriptor d = new AxisDescriptor();
      d.setSharedRange(false);
      String written = xml(d);

      assertTrue(written.contains("userSharedRange=\"false\""), written);
      AxisDescriptor loaded = parse(written);
      assertFalse(loaded.isSharedRange());
      assertFalse(loaded.isUserSharedRange(), "a seeded off stays the seed's");
   }

   @Test
   void anAuthorsSharedRangeIsWritten() throws Exception {
      AxisDescriptor d = new AxisDescriptor();
      d.setAuthorSharedRange(true);
      String written = xml(d);

      assertTrue(written.contains("userSharedRange=\"true\""), written);
      AxisDescriptor loaded = parse(written);
      assertTrue(loaded.isSharedRange());
      assertTrue(loaded.isUserSharedRange());
   }

   @Test
   void aCopyKeepsTheFlag() {
      AxisDescriptor d = new AxisDescriptor();
      d.setAuthorSharedRange(false);

      AxisDescriptor copy = d.clone();

      assertFalse(copy.isSharedRange());
      assertTrue(copy.isUserSharedRange());
   }

   @Test
   void theFlagIsPartOfTheContent() {
      // a content copy skips descriptors it finds equal, so a flag-only change would be lost
      AxisDescriptor authored = new AxisDescriptor();
      authored.setAuthorSharedRange(false);
      AxisDescriptor seeded = new AxisDescriptor();
      seeded.setSharedRange(false);

      assertFalse(authored.equalsContent(seeded));
      assertTrue(authored.equalsContent(authored.clone()));
   }

   // the bytes an older build wrote: no flag attribute
   private static String oldFile(AxisDescriptor d) {
      return xml(d).replaceAll(" userSharedRange=\"[a-z]*\"", "");
   }

   private static String xml(AxisDescriptor d) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      d.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static AxisDescriptor parse(String xml) throws Exception {
      AxisDescriptor d = new AxisDescriptor();
      d.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return d;
   }
}
