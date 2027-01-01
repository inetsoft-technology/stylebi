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
package inetsoft.uql.asset;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XNode;
import inetsoft.uql.XRepository;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.util.Config;
import inetsoft.util.IndexedStorage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #86431: {@link AbstractAssetEngine#walkPhysicalEntries}, the tables of a database from the
 * meta data it is given (criteria 4i, 20b, 21a).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                 PhysicalEntriesWalkTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PhysicalEntriesWalkTest {
   @Configuration
   static class Beans {
      // the SQL helper of a table's qualified name asks it for the database type
      @Bean
      Config config() {
         Config config = mock(Config.class);
         when(config.getJDBCType(any())).thenReturn("H2");
         return config;
      }
   }

   private AbstractAssetEngine engine;
   private MockedStatic<XRepository> repository;
   private AssetEntry source;

   @BeforeEach
   void setUp() throws Exception {
      JDBCDataSource xds = mock(JDBCDataSource.class);
      when(xds.getFullName()).thenReturn("Sales");
      when(xds.getDriver()).thenReturn("org.h2.Driver");
      when(xds.getURL()).thenReturn("jdbc:h2:mem:sales");
      when(xds.getDatabaseTypeString()).thenReturn("jdbc");
      XRepository rep = mock(XRepository.class);
      when(rep.getDataSource("Sales")).thenReturn(xds);
      repository = mockStatic(XRepository.class);
      repository.when(XRepository::getRepository).thenReturn(rep);
      engine = mock(AbstractAssetEngine.class, CALLS_REAL_METHODS);
      doReturn(mock(IndexedStorage.class)).when(engine).getStorage(any());
      source = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE,
                              "Sales", null);
      source.setProperty("prefix", "Sales");
   }

   @AfterEach
   void tearDown() {
      repository.close();
   }

   private static XNode node(String name, String type, XNode... children) {
      XNode node = new XNode(name);

      if(type != null) {
         node.setAttribute("type", type);
      }

      for(XNode child : children) {
         node.addChild(child, true, false);
      }

      return node;
   }

   // one TABLE folder with the schema SA holding ORDERS
   private static XNode answer(XNode mtype) {
      String type = (String) mtype.getAttribute("type");

      return switch(type) {
         case "DBPROPERTIES" -> node("Sales", null);
         case "TABLETYPES" -> node("Sales", null, node("TABLE", null),
                                   node("PROCEDURE", null));
         case "SCHEMAS" -> node("Sales", null, node("SA", null));
         case "SCHEMATABLES_TABLE" -> node("Sales", null, node("ORDERS", "TABLE"));
         default -> null;
      };
   }

   @Test
   void visitsTheFoldersAndTablesWithTheFoldersAboveThem() throws Exception {
      Map<String, String> visited = new LinkedHashMap<>();

      boolean complete = engine.walkPhysicalEntries(
         source, null, true, (session, xds, mtype) -> answer(mtype),
         (entry, folders) -> visited.put(
            entry.getType() + " " + entry.getPath() + " " + entry.getProperty("prefix"),
            String.join(",", folders.stream().map(AssetEntry::getName).toList())));

      assertTrue(complete);
      assertEquals(List.of("PHYSICAL_FOLDER Sales/TABLE Sales",
                           "PHYSICAL_FOLDER Sales/TABLE/SA Sales",
                           "PHYSICAL_TABLE Sales/TABLE/SA/ORDERS Sales"),
                   List.copyOf(visited.keySet()));
      assertEquals(List.of("", "TABLE", "TABLE,SA"), List.copyOf(visited.values()));
   }

   @Test
   void isIncompleteWhenTheTablesAreNotAvailable() throws Exception {
      List<AssetEntry> visited = new ArrayList<>();

      boolean complete = engine.walkPhysicalEntries(
         source, null, true,
         (session, xds, mtype) ->
            "SCHEMATABLES_TABLE".equals(mtype.getAttribute("type")) ? null : answer(mtype),
         (entry, folders) -> visited.add(entry));

      assertFalse(complete);
      assertTrue(visited.stream().noneMatch(AssetEntry::isPhysicalTable));
   }

   @Test
   void noTableWithoutPhysicalTablePermission() throws Exception {
      doReturn(false).when(engine).checkPermission(any(), any(), anyString(), any());

      assertTrue(engine.walkPhysicalEntries(
         source, null, true, (session, xds, mtype) -> fail("must not read"),
         (entry, folders) -> fail("must not visit")));
   }
}
