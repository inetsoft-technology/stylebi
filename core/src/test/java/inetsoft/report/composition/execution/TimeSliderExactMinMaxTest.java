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
package inetsoft.report.composition.execution;

import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A number range slider on a double-typed column whose data are DECIMAL(19,0) or BIGINT values
 * around 2^53 gets one tick per value, on the pushed table and on a mirror that is aggregated
 * in memory, where the min/max reach the slider through the query's MIN/MAX columns. A genuine
 * DOUBLE column keeps the double grid (bug #82941).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  CompositeSliderStringRangeCollationTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TimeSliderExactMinMaxTest {
   // the connection pool of the shared test config always returns this database
   private static final String DB = "memory:bug82975";
   private static final long P = 9007199254740992L; // 2^53
   private static final long F = 18014398509481984L; // 2^54
   private static final List<String> EXACT_TICKS = List.of(
      "9007199254740991", "9007199254740992", "9007199254740993", "9007199254740994",
      "9007199254740995");

   @BeforeAll
   static void createTable() throws Exception {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");

      try(Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table t82941");
         }
         catch(Exception ignore) {
            // not created yet
         }

         stmt.executeUpdate("create table t82941 (k varchar(5), v bigint, d decimal(19,0), " +
                               "f double, h decimal(21,1), g decimal(21,1))");
         long[] vals = { P, P, P + 1, P + 2, P + 3, P - 1 };
         String[] ks = { "K1", "K2", "K3", "K4", "K5", "K11" };

         String[] hs = { "9007199254740991.5", "9007199254740992.0", "9007199254740992.5",
                         "9007199254740993.0", "9007199254740994.5", "9007199254740992.0" };
         String[] gs = { "9007199254740991.5", "9007199254740992.0", "9007199254740992.5",
                         "9007199254740992.0", "9007199254740992.0", "9007199254740992.0" };

         for(int i = 0; i < vals.length; i++) {
            stmt.executeUpdate("insert into t82941 values ('" + ks[i] + "', " + vals[i] + ", " +
                                  vals[i] + ", " + (F + 4L * (i % 5)) + ", " +
                                  hs[i] + ", " + gs[i] + ")");
         }
      }
   }

   @Test
   void decimalColumnGetsOneTickPerValueWhenPushed() throws Exception {
      assertEquals(EXACT_TICKS, ticks(false, "d"));
   }

   @Test
   void decimalColumnGetsOneTickPerValueInMemory() throws Exception {
      assertEquals(EXACT_TICKS, ticks(true, "d"));
   }

   @Test
   void decimalSqlExpressionGetsOneTickPerValueInMemory() throws Exception {
      assertEquals(EXACT_TICKS, ticks(true, "DEC"));
   }

   @Test
   void bigintColumnDeclaredDoubleGetsOneTickPerValueInMemory() throws Exception {
      assertEquals(EXACT_TICKS, ticks(true, "v"));
   }

   @Test
   void doubleColumnKeepsDoubleTicks() throws Exception {
      for(boolean mirror : new boolean[] { false, true }) {
         List<String> ticks = ticks(mirror, "f");
         assertFalse(ticks.isEmpty());

         for(String tick : ticks) {
            BigDecimal exact = new BigDecimal(tick);
            assertEquals(0, exact.compareTo(new BigDecimal(exact.doubleValue())),
                         "tick " + tick + " is not a double value (mirror " + mirror + ")");
         }
      }
   }

   // bug #85402: DECIMAL(21,1) values around 2^53 with fractions a double can't hold
   @Test
   void fractionsAroundTheDoubleLimitGetWholeTicks() throws Exception {
      for(boolean mirror : new boolean[] { false, true }) {
         assertEquals(EXACT_TICKS, ticks(mirror, "h"), "mirror " + mirror);
      }
   }

   // min and max round to the same double
   @Test
   void fractionsThatRoundTogetherGetWholeTicks() throws Exception {
      for(boolean mirror : new boolean[] { false, true }) {
         assertEquals(EXACT_TICKS.subList(0, 3), ticks(mirror, "g"), "mirror " + mirror);
      }
   }

   // with no saved selection the range starts at the first tick, so the minimum row is in it
   @Test
   void defaultFractionSelectionStartsAtTheMinimum() throws Exception {
      for(boolean mirror : new boolean[] { false, true }) {
         for(String col : new String[] { "h", "g" }) {
            TimeSliderVSAssembly slider = slider(mirror, col);
            SelectionList selected = slider.getStateSelectionList();
            assertNotNull(selected);
            assertEquals(EXACT_TICKS.get(0), selected.getSelectionValue(0).getValue(),
                         col + " mirror " + mirror);
         }
      }
   }

   private List<String> ticks(boolean mirror, String col) throws Exception {
      SelectionList list = slider(mirror, col).getSelectionList();
      List<String> ticks = new ArrayList<>();

      for(int i = 0; list != null && i < list.getSelectionValueCount(); i++) {
         ticks.add(list.getSelectionValue(i).getValue());
      }

      return ticks;
   }

   private TimeSliderVSAssembly slider(boolean mirror, String col) throws Exception {
      AssetDataCache.getCache().clearCache();
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly t1 = sqlTable(ws);
      String tname = "T1";

      if(mirror) {
         MirrorTableAssembly table = new MirrorTableAssembly(ws, "M", t1);
         ws.addAssembly(table);
         table.update();
         table.setSQLMergeable(false);
         tname = "M";
      }

      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, "S1");
      SingleTimeInfo tinfo = new SingleTimeInfo();
      ColumnRef ref = new ColumnRef(new AttributeRef(null, col));
      ref.setDataType(XSchema.DOUBLE);
      tinfo.setDataRef(ref);
      tinfo.setRangeTypeValue(TimeInfo.NUMBER);
      // the fraction columns keep the default increment
      if(!"h".equals(col) && !"g".equals(col)) {
         tinfo.setRangeSizeValue(1);
      }

      slider.setTimeInfo(tinfo);
      slider.setUpperInclusiveValue(true);
      slider.setTableName(tname);
      vs.addAssembly(slider);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/S82941",
         null, OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox vbox = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                   false, entry);
      AssetQuerySandbox wbox = new AssetQuerySandbox(vbox.getWorksheet());
      Field wf = ViewsheetSandbox.class.getDeclaredField("wbox");
      wf.setAccessible(true);
      wf.set(vbox, wbox);

      TimeSliderVSAQuery query = new TimeSliderVSAQuery(vbox, "S1");
      query.refreshSelectionValue(query.getData());
      return slider;
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      String text = "select t82941.k, t82941.v, t82941.d, t82941.f, t82941.h, t82941.g " +
         "from t82941";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82975");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);
      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(false);
      ColumnSelection columns = new ColumnSelection();
      // the BIGINT column v is declared double, as a worksheet column can be
      String[][] defs = { { "k", XSchema.STRING }, { "v", XSchema.DOUBLE },
                          { "d", XSchema.DOUBLE }, { "f", XSchema.DOUBLE },
                          { "h", XSchema.DOUBLE }, { "g", XSchema.DOUBLE } };

      for(String[] def : defs) {
         ColumnRef ref = new ColumnRef(new AttributeRef(def[0]));
         ref.setDataType(def[1]);
         columns.addAttribute(ref);
      }

      ExpressionRef exp = new ExpressionRef(null, "DEC");
      exp.setExpression("CAST(field['v'] AS DECIMAL(19,0))");
      ColumnRef dec = new ColumnRef(exp);
      dec.setDataType(XSchema.DOUBLE);
      dec.setSQL(true);
      columns.addAttribute(dec);
      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }
}
