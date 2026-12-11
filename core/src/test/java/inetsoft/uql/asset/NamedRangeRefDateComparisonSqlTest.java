/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.test.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83664: the SQL group expression of a custom date comparison period must keep every
 * moment of the end day. The end value is 23:59:59.999 but the SQL literal has no fraction, so the
 * rows after the last whole second of the end day fell into the "no period" group. The fix varies
 * with the DC group only (the end becomes an exclusive next-day bound); other date named groups
 * keep their expression. Run on embedded Derby with a TIMESTAMP and a DATE column.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class NamedRangeRefDateComparisonSqlTest {
   private static final String URL =
      "jdbc:derby:memory:nrdc_" + UUID.randomUUID().toString().replace("-", "");

   @BeforeAll
   static void createDatabase() throws SQLException {
      DriverManager.getConnection(URL + ";create=true").close();
   }

   @AfterAll
   static void dropDatabase() {
      try {
         DriverManager.getConnection(URL + ";drop=true").close();
      }
      catch(SQLException ex) {
         // Derby reports the drop of a database as an error
      }
   }

   @Test
   void timestampColumnKeepsEndDaySubSecondRows() throws Exception {
      List<String> labels = bySql(dcRef(XSchema.TIME_INSTANT), "TIMESTAMP",
         ts("2020-02-28 23:59:59.999"), ts("2020-02-29 00:00:00"), ts("2020-02-29 23:59:59"),
         ts("2020-02-29 23:59:59.997"), ts("2020-03-01 00:00:00"), ts("2020-03-01 12:00:00"),
         ts("2020-03-01 23:59:59"), ts("2020-03-01 23:59:59.997"),
         ts("2020-03-01 23:59:59.999"), ts("2020-03-02 00:00:00"), ts("2019-12-31 23:59:59.500"),
         ts("2019-12-31 00:00:00"), ts("2019-12-30 23:59:59.999"));

      assertEquals(Arrays.asList("", "P2", "P2", "P2", "P2", "P2", "P2", "P2", "P2", "",
                                 "P1", "P1", ""),
                   labels);
   }

   @Test
   void dateColumnKeepsStartAndEndDay() throws Exception {
      List<String> labels = bySql(dcRef(XSchema.DATE), "DATE",
         "2020-02-28", "2020-02-29", "2020-03-01", "2020-03-02");

      assertEquals(Arrays.asList("", "P2", "P2", ""), labels);
   }

   @Test
   void expressionUsesExclusiveNextDayBoundOnlyForDcGroup() {
      String sql = dcRef(XSchema.TIME_INSTANT).getExpression();

      assertTrue(sql.contains("< {ts '2020-01-01 00:00:00'}"), sql);
      assertTrue(sql.contains("< {ts '2020-03-02 00:00:00'}"), sql);
      assertFalse(sql.contains("<="), sql);
   }

   @Test
   void otherDateNamedGroupKeepsInclusiveEnd() {
      NamedRangeRef dc = dcRef(XSchema.TIME_INSTANT);
      DCNamedGroupInfo dcInfo = (DCNamedGroupInfo) dc.getNamedGroupInfo();
      // the same conditions from a group that is not a date comparison group
      SNamedGroupInfo info = new SNamedGroupInfo() {
         @Override
         public inetsoft.uql.ConditionList getGroupCondition(String name) {
            return dcInfo.getGroupCondition(name);
         }
      };
      info.setDataRef(dcInfo.getDataRef());

      for(String name : dcInfo.getGroups(false)) {
         info.setGroupValue(name, dcInfo.getGroupValue(name));
      }

      NamedRangeRef ref = new NamedRangeRef("grouped", dcInfo.getDataRef());
      ref.setDBType("derby");
      ref.setDataType(XSchema.STRING);
      ref.setBaseDataType(XSchema.TIME_INSTANT);
      ref.setNamedGroupInfo(info);

      String sql = ref.getExpression();
      assertTrue(sql.contains("<= {ts '2020-03-01 23:59:59'}"), sql);
      assertFalse(sql.contains("2020-03-02 00:00:00"), sql);
   }

   // custom periods 2019-12-31..2019-12-31 (P1) and 2020-02-29..2020-03-01 (P2)
   private static NamedRangeRef dcRef(String type) {
      AttributeRef column = new AttributeRef("x");
      column.setDataType(type);
      List<DatePeriod> list = new ArrayList<>();
      list.add(new DatePeriod(day("2019-12-31"), day("2019-12-31")));
      list.add(new DatePeriod(day("2020-02-29"), day("2020-03-01")));
      CustomPeriods periods = new CustomPeriods();
      periods.setDatePeriods(list);
      DCNamedGroupInfo info = DateComparisonUtil.createCustomRangeNameGroup(periods);
      info.setDataRef(column);
      NamedRangeRef ref = new NamedRangeRef("grouped", column);
      ref.setDBType("derby");
      ref.setDataType(XSchema.STRING);
      ref.setBaseDataType(type);
      ref.setNamedGroupInfo(info);
      return ref;
   }

   private static java.util.Date day(String day) {
      return java.util.Date.from(LocalDate.parse(day).atStartOfDay(ZoneId.systemDefault()).toInstant());
   }

   private static Timestamp ts(String value) {
      return Timestamp.valueOf(value);
   }

   /** The label of each probe from the SQL expression, labels P1/P2 for the two periods. */
   private static List<String> bySql(NamedRangeRef ref, String sqlType, Object... probes)
      throws SQLException
   {
      DCNamedGroupInfo info = (DCNamedGroupInfo) ref.getNamedGroupInfo();
      String[] names = info.getGroups(false);
      String expression = ref.getExpression().replace("field['x']", "x");

      if("TIMESTAMP".equals(sqlType)) {
         // the start of a period is a {d '...'} literal, which Derby (unlike the databases the
         // SQLHelpers rewrite it for) does not compare with a TIMESTAMP column
         expression = expression.replaceAll("[{]d '([0-9-]+)'[}]", "{ts '$1 00:00:00'}");
      }
      else {
         // Derby does not compare a DATE column with a {ts} literal; the bounds are midnights
         expression = expression.replaceAll("[{]ts '([0-9-]+) 00:00:00'[}]", "{d '$1'}");
      }

      List<String> labels = new ArrayList<>();

      try(Connection conn = DriverManager.getConnection(URL);
          Statement st = conn.createStatement())
      {
         st.execute("create table probe (id int, x " + sqlType + ")");

         try {
            try(PreparedStatement ps = conn.prepareStatement("insert into probe values (?, ?)")) {
               for(int i = 0; i < probes.length; i++) {
                  ps.setInt(1, i);
                  ps.setObject(2, probes[i] instanceof String ?
                     java.sql.Date.valueOf((String) probes[i]) : probes[i]);
                  ps.executeUpdate();
               }
            }

            try(ResultSet rs = st.executeQuery(
               "select " + expression + " from probe order by id"))
            {
               while(rs.next()) {
                  String label = rs.getString(1);
                  int idx = Arrays.asList(names).indexOf(label);
                  labels.add(idx < 0 ? label : "P" + (idx + 1));
               }
            }
         }
         finally {
            st.execute("drop table probe");
         }
      }

      return labels;
   }
}
