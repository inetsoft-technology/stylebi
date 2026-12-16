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
package inetsoft.uql.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Without a support bean, {@link SheetExtensionSupport#get()} returns the community default: a
 * viewsheet is written without extension content, extension elements in a saved viewsheet are
 * ignored, and the open, refresh and save hooks change nothing.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SheetExtensionSupportDefaultTest {
   @Test
   void getReturnsTheDefaultSupportWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultSheetExtensionSupport.class, SheetExtensionSupport.get());
   }

   @Test
   void extensionDataIsNotWritten() throws Exception {
      Viewsheet vs = new Viewsheet(worksheetEntry());
      String before = write(vs);
      vs.setExtensionData("info", "extension value");

      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      SheetExtensionSupport.get().writeViewsheetXML(vs, writer);
      writer.flush();

      assertEquals("", out.toString());
      assertEquals(before, write(vs), "the viewsheet XML is the same with extension data");
   }

   /**
    * The resource holds elements that only an extension writes (unknown elements to the
    * community viewsheet). They are ignored on read, and dropped when the sheet is written again.
    */
   @Test
   void unknownExtensionElementsAreIgnoredOnRead() throws Exception {
      String plain = write(new Viewsheet(worksheetEntry()));
      String withExtension = insertIntoRoot(plain, readResource("sheet-extension-elements.xml"));
      assertTrue(withExtension.contains("<extensionInfo"));

      Viewsheet expected = parse(plain);
      Viewsheet actual = assertDoesNotThrow(() -> parse(withExtension));

      assertNull(actual.getExtensionData("extensionInfo"));
      assertEquals(Map.of(), SheetExtensionSupport.get().getViewsheetInfoProperties(actual));
      String rewritten = write(actual);
      assertFalse(rewritten.contains("extensionInfo"), rewritten);
      assertFalse(rewritten.contains("extensionSessionId"), rewritten);
      assertEquals(write(expected), rewritten);
   }

   @Test
   void newSheetsGetNoExtensionData() {
      SheetExtensionSupport support = SheetExtensionSupport.get();
      List<AssetEntry> sources = List.of(worksheetEntry());
      Map<String, Object> attributes = new HashMap<>();
      attributes.put("sheet", true);
      attributes.put("hostRuntimeId", "rt-1");
      attributes.put("missing", null);

      // an ordinary viewsheet is created, bound to the first data source
      assertNull(support.prepareNewSheet(attributes, sources, principal()));
      assertNull(support.prepareNewSheet(Map.of(), null, principal()));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      support.afterNewSheet(rvs, attributes);
      verifyNoInteractions(rvs);

      Viewsheet vs = new Viewsheet(worksheetEntry());
      support.initSheet(vs, Map.of("info", "value"));
      support.initSheet(vs, null);
      assertNull(vs.getExtensionData("info"));
      assertEquals(Map.of(), support.getViewsheetInfoProperties(vs));
      assertEquals(Map.of(), support.getViewsheetInfoProperties(null));
      assertEquals(Map.of(), support.getPrincipalProperties(null));
   }

   @Test
   void openingATemporarySheetLeavesTheEntryAlone() {
      AssetEntry entry = worksheetEntry();
      Set<String> keys = new HashSet<>(entry.getPropertyKeys());

      SheetExtensionSupport.get().beforeOpenTemporary(entry, Map.of("info", "value"));
      SheetExtensionSupport.get().beforeOpenTemporary(entry, null);

      assertEquals(keys, entry.getPropertyKeys());
   }

   @Test
   void openingCreatesNoCopy() throws Exception {
      SheetExtensionSupport support = SheetExtensionSupport.get();
      AssetEntry entry = viewsheetEntry();
      Map<String, Object> attributes = Map.of("copy", true, "hostRuntimeId", "rt-1");

      assertNull(support.beforeOpen(attributes, entry.toIdentifier(), principal()));
      assertNull(support.beforeOpen(Map.of(), null, principal()));
      assertDoesNotThrow(() -> support.afterOpen(attributes, entry.toIdentifier(), principal()));
      assertDoesNotThrow(() -> support.discardOpenCopy(entry, principal()));
   }

   @Test
   void savingUsesTheTargetEntryAndRunsTheSaveOnce() throws Exception {
      SheetExtensionSupport support = SheetExtensionSupport.get();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      AssetRepository repository = mock(AssetRepository.class);
      AssetEntry original = viewsheetEntry();
      AssetEntry target = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                         "folder/copy", null);

      assertSame(target, support.prepareSaveEntry(rvs, original, target, "global", repository,
                                                  principal()));

      AtomicInteger runs = new AtomicInteger();
      support.saveSheet(rvs, principal(), target, runs::incrementAndGet);
      assertEquals(1, runs.get());

      Exception failure = new IOException("save failed");
      assertSame(failure, assertThrows(IOException.class, () -> support.saveSheet(
         rvs, principal(), target, () -> { throw failure; })));

      support.afterSave(rvs, original, target, principal());
      verifyNoInteractions(rvs, repository);
   }

   @Test
   void refreshAndLayoutHooksChangeNothing() throws Exception {
      SheetExtensionSupport support = SheetExtensionSupport.get();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = new Viewsheet(worksheetEntry());
      String before = write(vs);

      support.onRefresh(rvs, Map.of("hostRuntimeId", "rt-1"), new Dimension(800, 600));
      support.onRefresh(rvs, Map.of(), null);
      support.prepareMaxMode(vs, new Dimension(800, 600));
      support.enforceLayout(vs);
      support.releaseTemporaryResources(vs, principal());

      verifyNoInteractions(rvs);
      assertEquals(before, write(vs));
   }

   private static AssetEntry worksheetEntry() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "ws1", null);
   }

   private static AssetEntry viewsheetEntry() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                            "folder/sheet", null);
   }

   private static Principal principal() {
      return new SRPrincipal(new IdentityID("alice", "host-org"));
   }

   private static String write(Viewsheet vs) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      vs.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static Viewsheet parse(String xml) throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return vs;
   }

   /** Puts the fragment at the end of the root element, as children of the viewsheet. */
   private static String insertIntoRoot(String xml, String fragment) {
      int end = xml.lastIndexOf("</assembly>");
      assertTrue(end > 0, xml);
      return xml.substring(0, end) + fragment + xml.substring(end);
   }

   private String readResource(String name) throws IOException {
      try(InputStream in = getClass().getResourceAsStream(name)) {
         assertNotNull(in, name);
         return new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}
