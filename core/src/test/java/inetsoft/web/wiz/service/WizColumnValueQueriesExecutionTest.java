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

package inetsoft.web.wiz.service;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.XNode;
import inetsoft.uql.XRepository;
import inetsoft.uql.XTableNode;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.Drivers;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.lang.reflect.Constructor;
import java.sql.Connection;
import java.sql.Statement;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs the column-value list and exists queries through JDBCHandler -- the handler XRepository's
 * engine dispatches a JDBC query to, which turns the $(wiz_vN) variables into PreparedStatement
 * parameters via VarSQL -- against an in-memory Derby database. Derby is the strict case for the
 * exists predicate: it rejects a function applied to an untyped parameter.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  WizColumnValueQueriesExecutionTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizColumnValueQueriesExecutionTest {
   private static final String DB = "memory:wizcolumnvalues";

   @Configuration
   static class JdbcConfig {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      @Bean
      public Plugins plugins(BlobStorageManager blobStorageManager, Cluster cluster,
                             ApplicationEventPublisher eventPublisher)
      {
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster,
                            eventPublisher);
      }

      @Bean
      public ConnectionPoolFactory connectionPoolFactory() {
         DataSource ds = derby();
         ConnectionPoolFactory factory = mock(ConnectionPoolFactory.class);
         when(factory.getConnectionPool(any(), any())).thenReturn(ds);
         return factory;
      }

      @Bean
      public Drivers drivers(Plugins plugins, ConnectionPoolFactory connectionPoolFactory) {
         return new Drivers(plugins, connectionPoolFactory);
      }

      @Bean
      public Config config(Plugins plugins) {
         return new Config(plugins);
      }

      // SQLHelper asks the repository for Derby's product version; a mock answers nothing.
      @Bean
      public XRepository xRepository() throws Exception {
         XRepository repository = mock(XRepository.class);
         when(repository.getDataSource(any(String.class))).thenReturn(dataSource());
         return repository;
      }
   }

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table CUST");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table CUST (NAME varchar(40))");
         stmt.executeUpdate("insert into CUST values ('O''Brien'), ('Smith'), ('smith '), " +
                            "('Jones'), ('Jones'), (null)");
      }
   }

   @Test
   void listReturnsTheDistinctStoredValues() throws Exception {
      WizColumnValueQueries.Built built =
         WizColumnValueQueries.listForTest(dataSource(), "CUST", "NAME", "string", 100, 15);

      List<Object> rows = run(built);
      assertEquals(Set.of("O'Brien", "Smith", "smith ", "Jones"), nonNull(rows));
      assertEquals(rows.size(), new HashSet<>(rows).size(), "DISTINCT: " + rows);
   }

   @Test
   void existsMatchesTrimmedCaseInsensitivelyAndReturnsStoredSpellings() throws Exception {
      WizColumnValueQueries.Built built = WizColumnValueQueries.existsForTest(
         dataSource(), "CUST", "NAME", "string", List.of(" o'brien ", "SMITH", "Nobody"), 100, 15);

      assertEquals(Set.of("O'Brien", "Smith", "smith "), nonNull(run(built)));
   }

   @Test
   void existsWithOnlyAQuoteValueFindsIt() throws Exception {
      WizColumnValueQueries.Built built = WizColumnValueQueries.existsForTest(
         dataSource(), "CUST", "NAME", "string", List.of("O'Brien"), 100, 15);

      assertEquals(Set.of("O'Brien"), nonNull(run(built)));
   }

   private static List<Object> run(WizColumnValueQueries.Built built) throws Exception {
      JDBCHandler handler = new JDBCHandler();
      handler.connect(built.query().getDataSource(), built.vars());
      XNode node = handler.execute(built.query(), built.vars(), null, null);
      assertInstanceOf(XTableNode.class, node);
      XTableNode table = (XTableNode) node;
      List<Object> rows = new ArrayList<>();

      try {
         while(table.next()) {
            rows.add(table.getObject(0));
         }
      }
      finally {
         table.close();
      }

      return rows;
   }

   private static Set<Object> nonNull(List<Object> rows) {
      Set<Object> out = new HashSet<>();

      for(Object v : rows) {
         if(v != null) {
            out.add(v);
         }
      }

      return out;
   }

   private static JDBCDataSource dataSource() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("wizcolumnvalues");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      return ds;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
