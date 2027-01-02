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
package inetsoft.uql.asset.sync;

import inetsoft.test.*;
import inetsoft.uql.XRepository;
import inetsoft.uql.xmla.XMLADataSource;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85745: a data source rename or move must rewrite only the references whose data source
 * is exactly the renamed one, and applying several rename infos of the same move to one sheet
 * must not rewrite an already renamed path again.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  DataSourceRenameExactMatchTest.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceRenameExactMatchTest {
   @Configuration
   static class Config {
      @Bean
      XRepository repository() {
         return mock(XRepository.class);
      }
   }

   @Autowired
   private XRepository repository;

   // old stored value, old name, new name, expected stored value
   static String[] cases() {
      return new String[] {
         "SRC, SRC, NEW, NEW",
         "G/SRC, SRC, NEW, G/SRC",
         "XSRC, SRC, NEW, XSRC",
         "SRC, SRC, F/SRC, F/SRC",
         "F/SRC, SRC, F/SRC, F/SRC",
         "F/SRC, F/SRC, SRC, SRC",
         "P/F/SRC, F/SRC, SRC, P/F/SRC"
      };
   }

   @ParameterizedTest
   @MethodSource("cases")
   void sqlTable(String row) throws Exception {
      String[] c = row.split(", ");

      for(int type : new int[] { RenameInfo.DATA_SOURCE, RenameInfo.DATA_SOURCE_FOLDER }) {
         Document doc = worksheet(c[0]);
         new AssetSQLTableDependencyTransformer(null).renameWSSources(
            doc.getDocumentElement(),
            new RenameInfo(c[1], c[2], RenameInfo.SQL_TABLE | type));

         assertEquals(List.of(c[3]), values(doc, "prefix"));
         assertEquals(List.of(c[3]), values(doc, "source"));
      }
   }

   @ParameterizedTest
   @MethodSource("cases")
   void physicalTable(String row) throws Exception {
      String[] c = row.split(", ");

      for(int type : new int[] { RenameInfo.DATA_SOURCE, RenameInfo.DATA_SOURCE_FOLDER }) {
         Document doc = worksheet(c[0]);
         new AssetPhyTableDependencyTransformer(null).renameWSSources(
            doc.getDocumentElement(),
            new RenameInfo(c[1], c[2], RenameInfo.PHYSICAL_TABLE | type));

         assertEquals(List.of(c[3]), values(doc, "prefix"));
         assertEquals(List.of(c[3]), values(doc, "source"));
      }
   }

   @ParameterizedTest
   @MethodSource("cases")
   void logicalModelTable(String row) throws Exception {
      String[] c = row.split(", ");

      for(int type : new int[] { RenameInfo.DATA_SOURCE, RenameInfo.DATA_SOURCE_FOLDER }) {
         Document doc = worksheet(c[0]);
         new AssetLMDependencyTransformer(null).renameWSSources(
            doc.getDocumentElement(),
            new RenameInfo(c[1], c[2], RenameInfo.LOGIC_MODEL | type));

         assertEquals(List.of(c[3]), values(doc, "prefix"));
      }
   }

   @ParameterizedTest
   @MethodSource("cases")
   void viewsheetSource(String row) throws Exception {
      String[] c = row.split(", ");

      for(int type : new int[] { RenameInfo.DATA_SOURCE, RenameInfo.DATA_SOURCE_FOLDER }) {
         Document doc = parse("<viewsheet><assemblies><oneAssembly><assembly><assemblyInfo>" +
            sourceInfo(c[0]) +
            "</assemblyInfo></assembly></oneAssembly></assemblies></viewsheet>");
         new AssetDependencyTransformer(null).renameSourceInfos(
            doc.getDocumentElement(),
            new RenameInfo(c[1], c[2], RenameInfo.LOGIC_MODEL | type));

         assertEquals(List.of(c[3]), values(doc, "prefix"));
      }
   }

   // one move yields a model info and a physical info, both rewrite every sourceInfo
   @Test
   void modelAndPhysicalInfosMoveOnce() throws Exception {
      Document doc = worksheet("SRC", "SRC");
      RenameInfo model = new RenameInfo("SRC", "F/SRC",
                                        RenameInfo.LOGIC_MODEL | RenameInfo.DATA_SOURCE);
      RenameInfo physical = new RenameInfo("SRC", "F/SRC",
                                           RenameInfo.PHYSICAL_TABLE | RenameInfo.DATA_SOURCE);

      new AssetLMDependencyTransformer(null).renameWSSources(doc.getDocumentElement(), model);
      new AssetPhyTableDependencyTransformer(null).renameWSSources(doc.getDocumentElement(),
                                                                   physical);

      assertEquals(List.of("F/SRC", "F/SRC"), values(doc, "prefix"));
   }

   // one physical info per table of the worksheet
   @Test
   void twoPhysicalTableInfosMoveOnce() throws Exception {
      Document doc = worksheet("SRC", "SRC");
      AssetPhyTableDependencyTransformer transformer = new AssetPhyTableDependencyTransformer(null);

      for(int i = 0; i < 2; i++) {
         transformer.renameWSSources(
            doc.getDocumentElement(),
            new RenameInfo("SRC", "F/SRC",
                           RenameInfo.PHYSICAL_TABLE | RenameInfo.DATA_SOURCE));
      }

      assertEquals(List.of("F/SRC", "F/SRC"), values(doc, "prefix"));
      assertEquals(List.of("F/SRC", "F/SRC"), values(doc, "source"));
   }

   @Test
   void entryPathsRewriteOnlyTheLeadingDataSource() throws Exception {
      Document doc = parse("<assetEntry><properties><property><key><![CDATA[entry.paths]]></key>" +
         "<value><![CDATA[SRC^_^TABLE^_^SRC_ORDERS]]></value></property></properties>" +
         "</assetEntry>");

      new AssetPhyTableDependencyTransformer(null).renameAssetEntry(
         doc.getDocumentElement(),
         new RenameInfo("SRC", "F/SRC", RenameInfo.PHYSICAL_TABLE | RenameInfo.DATA_SOURCE));

      assertEquals(List.of("F/SRC^_^TABLE^_^SRC_ORDERS"), values(doc, "value"));
   }

   @ParameterizedTest
   @CsvSource({
      "F/x/F/SRC, G/x/F/SRC",
      "F/aF/SRC, G/aF/SRC",
      "F/SRC, G/SRC"
   })
   void folderRenameReplacesOnlyTheLeadingFolder(String child, String expected) throws Exception {
      assertSame(repository, ConfigurationContext.getContext().getSpringBean(XRepository.class));
      // an XMLA source returns right after the new name is computed, so the name can be checked
      when(repository.getDataSource(child)).thenReturn(mock(XMLADataSource.class));

      try(MockedStatic<DependencyTransformer> transformer =
         mockStatic(DependencyTransformer.class, CALLS_REAL_METHODS))
      {
         transformer.when(() -> DependencyTransformer.createCubeDependencyInfo(any(), any()))
            .thenReturn(new RenameDependencyInfo());

         DependencyTransformer.createDependencyInfo("F", "G", List.of(child));

         transformer.verify(
            () -> DependencyTransformer.createCubeDependencyInfo(child, expected));
      }
   }

   private static String sourceInfo(String source) {
      return "<sourceInfo><prefix><![CDATA[" + source + "]]></prefix><source><![CDATA[" + source +
         "]]></source></sourceInfo>";
   }

   private static Document worksheet(String... sources) throws Exception {
      StringBuilder xml = new StringBuilder("<worksheet><assemblies>");

      for(String source : sources) {
         xml.append("<oneAssembly><assembly><assemblyInfo><source>")
            .append(sourceInfo(source))
            .append("</source></assemblyInfo></assembly></oneAssembly>");
      }

      return parse(xml.append("</assemblies></worksheet>").toString());
   }

   private static Document parse(String xml) throws Exception {
      return Tool.parseXML(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
                           "UTF-8", false, false);
   }

   private static List<String> values(Document doc, String tag) {
      NodeList nodes = doc.getElementsByTagName(tag);
      List<String> values = new ArrayList<>();

      for(int i = 0; i < nodes.getLength(); i++) {
         // skip the assemblyInfo/source wrapper of a worksheet sourceInfo
         if(!"assemblyInfo".equals(nodes.item(i).getParentNode().getNodeName())) {
            values.add(Tool.getValue((Element) nodes.item(i)));
         }
      }

      return values;
   }
}
