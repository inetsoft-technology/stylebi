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

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.CoreTool;
import inetsoft.web.wiz.WizControllerErrorHandler;
import inetsoft.web.wiz.controller.RawDataController;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bug #83813: a worksheet table whose read fails for a reason in its own definition must reach
 * the caller as a 400 carrying that reason, not as the generic "StyleBI-side bug" 500, whatever
 * the exception type the query layer throws. Runs the real query layer (embedded Derby), the real
 * {@code RawDataService}, {@code RawDataController} and {@code WizControllerErrorHandler}, with
 * the Accept header wiz-services sends, over both a SQL-query base table and a physical bound
 * table.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  WorksheetTableServiceProbeJdbcTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@Tag("database")
class RawDataServiceExportFailureJdbcTest {
   private static final String DB = "memory:probeload83813";
   private static final String DS = "probeload83813";
   private static final AtomicInteger RUN = new AtomicInteger();

   private enum Base { SQL_QUERY, PHYSICAL }

   private enum Route { SCRIPT_ERROR, LIKE_ON_NUMBER, HEALTHY }

   @Autowired
   private XRepository xrepository;

   @BeforeAll
   static void createTables() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         stmt.executeUpdate("create table prod83813x (id int, price double, name varchar(20))");

         for(int i = 1; i <= 5; i++) {
            stmt.executeUpdate(
               "insert into prod83813x values (" + i + ", " + (20 + i) + ".5, 'n" + i + "')");
         }
      }
   }

   @BeforeEach
   void streaming() throws Exception {
      SreeEnv.setProperty("replet.streaming", "true");
      CoreTool.clearUserMessage();
      when(xrepository.getDataSource(DS)).thenReturn(dataSource());
   }

   @AfterEach
   void reset() {
      SreeEnv.remove("replet.streaming");
      CoreTool.clearUserMessage();
   }

   private static JDBCDataSource dataSource() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName(DS);
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      return ds;
   }

   private static ColumnSelection columns() {
      ColumnSelection columns = new ColumnSelection();
      String[][] cols = { {"id", XSchema.INTEGER}, {"price", XSchema.DOUBLE}, {"name", XSchema.STRING} };

      for(String[] c : cols) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, c[0]));
         ref.setDataType(c[1]);
         columns.addAttribute(ref);
      }

      return columns;
   }

   private static TableAssembly baseTable(Worksheet ws, Base kind) throws Exception {
      if(kind == Base.PHYSICAL) {
         PhysicalBoundTableAssembly table = new PhysicalBoundTableAssembly(ws, "base");
         table.setSourceInfo(new SourceInfo(SourceInfo.PHYSICAL_TABLE, DS, "prod83813x"));
         table.setColumnSelection(columns(), false);
         table.setColumnSelection(columns(), true);
         ws.addAssembly(table);
         return table;
      }

      // a distinct where clause so each run is a new query, not a shared cached result
      String text = "select id, price, name from prod83813x where id > -" + RUN.incrementAndGet();
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = dataSource();
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("base");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "base");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(true);
      table.setColumnSelection(columns(), false);
      table.setColumnSelection(columns(), true);
      ws.addAssembly(table);
      return table;
   }

   private static Worksheet worksheet(Base kind, Route route) throws Exception {
      Worksheet ws = new Worksheet();
      TableAssembly base = baseTable(ws, kind);
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "m_B", base);
      ws.addAssembly(mirror);

      if(route == Route.HEALTHY) {
         return ws;
      }

      DataRef price = mirror.getColumnSelection(true).getAttribute("price");
      AssetCondition ac = new AssetCondition();
      ac.setType(XSchema.DOUBLE);

      if(route == Route.SCRIPT_ERROR) {
         ac.setOperation(XCondition.GREATER_THAN);
         ExpressionValue ev = new ExpressionValue();
         ev.setExpression("throw new Error(\"boom\")");
         ev.setType(ExpressionValue.JAVASCRIPT);
         ac.addValue(ev);
      }
      else {
         ac.setOperation(XCondition.LIKE);
         ac.addValue("2%");
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(price, ac, 0));
      mirror.setPreConditionList(list);
      return ws;
   }

   private static RawDataService serviceFor(Worksheet ws) throws Exception {
      AssetRepository repo = mock(AssetRepository.class);
      when(repo.getSheet(any(), any(), anyBoolean(), any())).thenReturn(ws);
      return new RawDataService(mock(XRepository.class), repo,
                                mock(inetsoft.web.portal.controller.database.DataSourceService.class));
   }

   private static String wsId() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "x", null)
         .toIdentifier();
   }

   private ResultActions export(Base kind, Route route) throws Exception {
      MockMvc mvc = MockMvcBuilders
         .standaloneSetup(new RawDataController(serviceFor(worksheet(kind, route))))
         .setControllerAdvice(new WizControllerErrorHandler()).build();
      return mvc.perform(get("/api/wiz/profiling/rawdata/export/worksheet/" +
                                Base64.getEncoder().encodeToString(
                                   wsId().getBytes(StandardCharsets.UTF_8)))
                            .param("tableName", "m_B")
                            .header("Accept", "text/csv, application/json"));
   }

   private void assertFailsWithCause(Base kind, Route route, String cause) throws Exception {
      export(kind, route)
         .andExpect(status().isBadRequest())
         .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
         .andExpect(jsonPath("$.error", containsString(cause)))
         .andExpect(jsonPath("$.error", not(containsString("StyleBI-side bug"))));
   }

   @Test
   void aScriptErrorInAConditionOverASqlQueryTableAnswers400WithTheScriptText() throws Exception {
      assertFailsWithCause(Base.SQL_QUERY, Route.SCRIPT_ERROR, "boom");
   }

   @Test
   void aLikeOnANumericColumnOverASqlQueryTableAnswers400WithTheDatabaseText() throws Exception {
      assertFailsWithCause(Base.SQL_QUERY, Route.LIKE_ON_NUMBER, "LIKE");
   }

   @Test
   void aScriptErrorInAConditionOverAPhysicalTableAnswers400WithTheScriptText() throws Exception {
      assertFailsWithCause(Base.PHYSICAL, Route.SCRIPT_ERROR, "boom");
   }

   @Test
   void aLikeOnANumericColumnOverAPhysicalTableAnswers400WithTheDatabaseText() throws Exception {
      assertFailsWithCause(Base.PHYSICAL, Route.LIKE_ON_NUMBER, "LIKE");
   }

   /** Control: the harness reads a healthy mirror of each base kind, so the 400s above are the
    *  failing conditions and not a broken harness. */
   @Test
   void aHealthyMirrorOfEitherBaseKindExportsItsRows() throws Exception {
      for(Base kind : Base.values()) {
         MvcResult res = export(kind, Route.HEALTHY).andReturn();
         assertEquals(200, res.getResponse().getStatus(),
                      kind + " " + res.getResponse().getContentAsString());
         assertEquals(6, res.getResponse().getContentAsString().trim().split("\n").length,
                      kind.name());
      }
   }

   private static EmbeddedDataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
