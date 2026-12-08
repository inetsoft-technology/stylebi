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

import inetsoft.test.*;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.uql.jdbc.ConnectionPoolFactory;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.jdbc.UniformSQL;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.Drivers;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  WizColumnValueQueriesTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizColumnValueQueriesTest {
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
      public Config config(Plugins plugins) {
         return new Config(plugins);
      }

      @Bean
      public Drivers drivers(Plugins plugins) {
         return new Drivers(plugins, mock(ConnectionPoolFactory.class));
      }
   }

   private static JDBCDataSource h2() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("h2ds");
      ds.setDriver("org.h2.Driver");
      ds.setURL("jdbc:h2:mem:wizcv");
      return ds;
   }

   private static String sql(WizColumnValueQueries.Built built) {
      UniformSQL sql = (UniformSQL) built.query().getSQLDefinition();
      sql.clearSQLString();
      return sql.getSQLString().replaceAll("\\s+", " ").trim();
   }

   @Test
   void listSelectsOnlyTheColumnDistinctWithTheGivenCap() throws Exception {
      WizColumnValueQueries.Built built =
         WizColumnValueQueries.listForTest(h2(), "CUSTOMERS", "STATE", "string", 1001, 15);

      String text = sql(built).toUpperCase();
      assertTrue(text.startsWith("SELECT DISTINCT"), text);
      assertTrue(text.contains("STATE"), text);
      assertEquals(1001, built.query().getMaxRows());
      assertEquals(15, built.query().getTimeout());
   }

   @Test
   void existsBindsEveryValueAsAVariableAndNeverAsSqlText() throws Exception {
      List<String> values = List.of(" O'Brien ", "back\\slash", "$(evil)");
      WizColumnValueQueries.Built built =
         WizColumnValueQueries.existsForTest(h2(), "CUSTOMERS", "NAME", "string", values, 100, 15);

      String text = sql(built);
      String upper = text.toUpperCase(Locale.ROOT);
      assertFalse(upper.contains("O'BRIEN"), text);
      assertFalse(upper.contains("BACK\\SLASH"), text);
      assertFalse(upper.contains("EVIL"), text);
      assertTrue(text.contains("$(wiz_v0), $(wiz_v1), $(wiz_v2))"), text);
      // the parameters are bound bare: no function is applied to an untyped parameter
      assertFalse(upper.contains("UPPER($(") || upper.contains("TRIM($("), text);
      // the probe values are normalized in Java, the column in SQL with portable LTRIM/RTRIM
      assertEquals("O'BRIEN", built.vars().get("wiz_v0"));
      assertEquals("BACK\\SLASH", built.vars().get("wiz_v1"));
      assertEquals("$(EVIL)", built.vars().get("wiz_v2"));
      assertTrue(upper.contains("UPPER(LTRIM(RTRIM(") && upper.contains("NAME") && upper.contains(" IN ("),
                 text);
      assertFalse(upper.contains("UPPER(TRIM("), text);
      assertEquals(100, built.query().getMaxRows());
   }

   @Test
   void mongoDriverDisablesDistinctLikeJdbcAgent() throws Exception {
      JDBCDataSource ds = h2();
      ds.setDriver("mongodb.jdbc.MongoDriver");
      WizColumnValueQueries.Built built =
         WizColumnValueQueries.listForTest(ds, "C", "S", "string", 10, 15);

      assertFalse(((UniformSQL) built.query().getSQLDefinition()).isDistinct());
   }
}
