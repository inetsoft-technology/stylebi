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
package inetsoft.uql.jdbc;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83055: the DB2 cast of a worksheet expression to double is dropped only for the casts
 * whose parameter marker DB2 types REAL. The marker that follows a cast is found with a lexical
 * scan, so quotes, identifiers and comments must not confuse it. The marker types are faked: the
 * probe statement (casts removed) is handed to a function that types the markers by position.
 */
@Tag("core")
class JDBCHandlerDb2UncastTest {
   private static final String DEC = "CAST(CAST(x.vv / 3 AS DECFLOAT(34)) AS DOUBLE)";
   private static final String REAL = "CAST(CAST(CAST(x.vv AS REAL) AS DECFLOAT(34)) AS DOUBLE)";
   private static final String REAL_PLAIN = "CAST(x.vv AS REAL)";
   private final List<String> probes = new ArrayList<>();

   /** Types the markers by a string such as "RDR": R is REAL, D is DECIMAL. */
   private String run(String sql, String types) {
      return JDBCHandler.uncastRealOperands(sql, probe -> {
         probes.add(probe);
         int[] result = new int[types.length()];

         for(int i = 0; i < result.length; i++) {
            result[i] = types.charAt(i) == 'R' ? Types.REAL : Types.DECIMAL;
         }

         return result;
      });
   }

   @Test
   void realCastIsDroppedAndDecimalCastKept() {
      assertEquals("select 1 where x.k = ? and " + REAL_PLAIN + " = ? and " + DEC + " = ?",
                   run("select 1 where x.k = ? and " + REAL + " = ? and " + DEC + " = ?", "DRD"));
      assertEquals("select 1 where " + DEC + " between ? and ? and " + REAL_PLAIN + " in (?, ?)",
                   run("select 1 where " + DEC + " between ? and ? and " + REAL + " in (?, ?)",
                       "DDRR"));
   }

   @Test
   void nothingRealKeepsTheSqlUnchanged() {
      String sql = "select 1 where r = ? and " + DEC + " = ?";
      assertSame(sql, run(sql, "RD"));
   }

   // an apostrophe in a double-quoted identifier is not a quote: the marker of the decimal cast
   // is the 4th, not the REAL one of "rr = ?"
   @Test
   void apostropheInIdentifierDoesNotShiftMarkers() {
      String sql = "select count(*) from (select vv, rr, id as \"o'k\" from t where id > ?) x " +
         "where x.\"o'k\" > ? and rr = ? and " + DEC + " = ?";
      assertSame(sql, run(sql, "DDRD"));
   }

   @Test
   void markersAndParenthesesInLiteralsAndIdentifiersAreSkipped() {
      String sql = "select '?)' as a, \"c?(\" from t where a = '?' and rr = ? and " + DEC +
         " = ? and b = 'it''s ?'";
      assertSame(sql, run(sql, "RD"));
      String sql2 = "select 1 where \"a\"\"?\" = ? and " + REAL + " = ?";
      assertEquals("select 1 where \"a\"\"?\" = ? and " + REAL_PLAIN + " = ?",
                   run(sql2, "DR"));
   }

   @Test
   void commentsAreSkipped() {
      String sql = "select 1 -- is it ? CAST(CAST( 'x\nwhere rr = ? /* ? and CAST(CAST( */ and " +
         DEC + " = ?";
      assertSame(sql, run(sql, "RD"));
      String sql2 = "select 1 /* ' */ where " + REAL + " = ? -- ?\n and x = ?";
      assertEquals("select 1 /* ' */ where " + REAL_PLAIN + " = ? -- ?\n and x = ?",
                   run(sql2, "RD"));
   }

   @Test
   void castInsideAStringOrCommentIsNotACast() {
      String sql = "select 'CAST(CAST(a AS DECFLOAT(34)) AS DOUBLE)' from t where rr = ?";
      assertSame(sql, run(sql, "R"));
      assertTrue(probes.isEmpty());
   }

   @Test
   void unbalancedQuotesKeepTheSqlUnchanged() {
      String sql = "select 'a from t where " + REAL + " = ?";
      assertSame(sql, run(sql, "R"));
      String sql2 = "select \"a from t where " + REAL + " = ?";
      assertSame(sql2, run(sql2, "R"));
      String sql3 = "select 1 /* from t where " + REAL + " = ?";
      assertSame(sql3, run(sql3, "R"));
      assertTrue(probes.isEmpty());
   }

   @Test
   void failedProbeKeepsTheSqlUnchanged() {
      String sql = "select 1 where " + REAL + " = ?";
      assertSame(sql, JDBCHandler.uncastRealOperands(sql, probe -> {
         throw new SQLException("prepare failed");
      }));
   }
}
