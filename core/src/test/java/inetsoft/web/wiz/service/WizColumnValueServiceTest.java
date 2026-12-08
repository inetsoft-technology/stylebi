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
import inetsoft.sree.security.ResourceAction;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.jdbc.ConnectionPoolFactory;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.Drivers;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.wiz.model.ColumnValuesExistResponse;
import inetsoft.web.wiz.model.ColumnValuesResponse;
import inetsoft.web.wiz.request.ColumnValuesExistRequest;
import inetsoft.web.wiz.request.ColumnValuesRequest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Constructor;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// SreeEnv (cache timeout) and JDBCDataSource need a minimal Spring context, as in WizColumnValueQueriesTest.
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  WizColumnValueServiceTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizColumnValueServiceTest {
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

   private final DataSourceService dss = mock(DataSourceService.class);
   private final MetadataApiService meta = mock(MetadataApiService.class);
   private final AtomicInteger runs = new AtomicInteger();
   private final AtomicReference<Runnable> refresh = new AtomicReference<>();
   private List<Object> rows = new ArrayList<>();
   private int colCount = 1;
   private Exception failure;

   private WizColumnValueService service() throws Exception {
      when(dss.checkPermission(eq("ds"), eq(ResourceAction.READ), any())).thenReturn(true);
      return new WizColumnValueService(mock(XRepository.class), dss, meta,
         (q, vars, p) -> {
            runs.incrementAndGet();
            if(failure != null) throw failure;
            return new ListTableNode(rows, colCount);
         },
         refresh::set,
         (table, attr, dtype, cap, p) -> null,
         (table, attr, dtype, values, cap, p) -> null);
   }

   private void table(String column, String type) throws Exception {
      XNode tableNode = new XNode("T");
      XTypeNode col = XSchema.createPrimitiveType(type);
      col.setName(column);
      tableNode.addChild(col);
      AssetEntry entry = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.PHYSICAL_TABLE, "ds/T", null);
      when(meta.resolveJdbcTable("ds", null, null, "T"))
         .thenReturn(new ResolvedJdbcTable(new JDBCDataSource(), entry, tableNode));
   }

   private static ColumnValuesRequest listReq(Integer max) {
      ColumnValuesRequest r = new ColumnValuesRequest();
      r.setDatasource("ds"); r.setTableName("T"); r.setColumn("STATE"); r.setMaxValues(max);
      return r;
   }

   private static XPrincipal user(String name) {
      XPrincipal p = mock(XPrincipal.class);
      when(p.getName()).thenReturn(name);
      return p;
   }

   @Test
   void deniesWithoutReadAndRunsNoQuery() throws Exception {
      WizColumnValueService s = service();
      when(dss.checkPermission(eq("ds"), eq(ResourceAction.READ), any())).thenReturn(false);
      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> s.listValues(listReq(10), user("u")));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      assertEquals(0, runs.get());
   }

   @Test
   void nonJdbcSourceIsUnsupported() throws Exception {
      WizColumnValueService s = service();
      when(meta.resolveJdbcTable("ds", null, null, "T"))
         .thenThrow(new UnsupportedDatasourceException("ds", "tabular"));
      assertEquals(ColumnValuesResponse.unsupported(), s.listValues(listReq(10), user("u")));
      assertEquals(0, runs.get());
   }

   @Test
   void unknownOrNonStringColumnIs422() throws Exception {
      WizColumnValueService s = service();
      table("OTHER", XSchema.STRING);
      assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, assertThrows(ResponseStatusException.class,
         () -> s.listValues(listReq(10), user("u"))).getStatusCode());
      table("STATE", XSchema.INTEGER);
      assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, assertThrows(ResponseStatusException.class,
         () -> s.listValues(listReq(10), user("u"))).getStatusCode());
   }

   @Test
   void truncationCountsRawRowsIncludingNull() throws Exception {
      WizColumnValueService s = service();
      table("STATE", XSchema.STRING);
      rows = new ArrayList<>(Arrays.asList("CA", "NY", null)); // cap = maxValues + 1 = 3
      ColumnValuesResponse r = s.listValues(listReq(2), user("u"));
      assertTrue(r.truncated());
      assertEquals(List.of("CA", "NY"), r.values());
   }

   @Test
   void fewerRowsThanTheCapIsComplete() throws Exception {
      WizColumnValueService s = service();
      table("STATE", XSchema.STRING);
      rows = new ArrayList<>(Arrays.asList("CA", "NY"));
      ColumnValuesResponse r = s.listValues(listReq(5), user("u"));
      assertFalse(r.truncated());
   }

   @Test
   void maxValuesIsClamped() {
      assertEquals(1000, WizColumnValueService.clampMaxValues(null));
      assertEquals(1, WizColumnValueService.clampMaxValues(0));
      assertEquals(5000, WizColumnValueService.clampMaxValues(999_999));
   }

   @Test
   void cacheIsPerUserAndClearedOnRefresh() throws Exception {
      WizColumnValueService s = service();
      table("STATE", XSchema.STRING);
      rows = new ArrayList<>(List.of("CA"));
      s.listValues(listReq(5), user("alice"));
      s.listValues(listReq(5), user("alice"));
      assertEquals(1, runs.get());
      s.listValues(listReq(5), user("bob"));
      assertEquals(2, runs.get());
      refresh.get().run();
      s.listValues(listReq(5), user("alice"));
      assertEquals(3, runs.get());
   }

   @Test
   void hiddenColumnIsForbidden() throws Exception {
      WizColumnValueService s = service();
      table("STATE", XSchema.STRING);
      colCount = 0;
      assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
         () -> s.listValues(listReq(5), user("u"))).getStatusCode());
   }

   @Test
   void timeoutIs504AndOtherFailuresAre422() throws Exception {
      WizColumnValueService s = service();
      table("STATE", XSchema.STRING);
      failure = new Exception("wrapped", new java.sql.SQLTimeoutException("timed out"));
      assertEquals(HttpStatus.GATEWAY_TIMEOUT, assertThrows(ResponseStatusException.class,
         () -> s.listValues(listReq(5), user("u"))).getStatusCode());
      failure = new Exception("syntax error");
      assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, assertThrows(ResponseStatusException.class,
         () -> s.listValues(listReq(5), user("u2"))).getStatusCode());
   }

   @Test
   void existsRejectsEmptyAndTooManyValuesAndReturnsStoredSpellings() throws Exception {
      WizColumnValueService s = service();
      table("STATE", XSchema.STRING);
      ColumnValuesExistRequest r = new ColumnValuesExistRequest();
      r.setDatasource("ds"); r.setTableName("T"); r.setColumn("STATE");
      r.setValues(List.of(" ", ""));
      assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
         () -> s.checkExists(r, user("u"))).getStatusCode());
      List<String> many = new ArrayList<>();
      for(int i = 0; i < 21; i++) many.add("v" + i);
      r.setValues(many);
      assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
         () -> s.checkExists(r, user("u"))).getStatusCode());
      r.setValues(List.of("california"));
      rows = new ArrayList<>(List.of("California"));
      assertEquals(new ColumnValuesExistResponse(true, List.of("California")), s.checkExists(r, user("u")));
   }

   /** One-column result whose rows come from a list. */
   static final class ListTableNode extends XTableNode {
      ListTableNode(List<Object> rows, int colCount) { this.rows = rows; this.colCount = colCount; }
      @Override public boolean next() { return ++i < rows.size(); }
      @Override public int getColCount() { return colCount; }
      @Override public String getName(int col) { return "STATE"; }
      @Override public Class getType(int col) { return String.class; }
      @Override public Object getObject(int col) { return rows.get(i); }
      @Override public XMetaInfo getXMetaInfo(int col) { return null; }
      @Override public boolean rewind() { i = -1; return true; }
      @Override public boolean isRewindable() { return true; }
      private final List<Object> rows;
      private final int colCount;
      private int i = -1;
   }
}
