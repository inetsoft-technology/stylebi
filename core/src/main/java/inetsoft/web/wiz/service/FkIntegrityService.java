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

import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.jdbc.JDBCHandler;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.wiz.model.FkIntegrityResponse;
import inetsoft.web.wiz.request.FkIntegrityRequest;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.regex.Pattern;

/**
 * Measures whether injecting an INNER join from a fact table to a foreign-key target would change
 * the dashboard's aggregates.
 *
 * <p>wiz-services wants to replace a range slider over a surrogate key (e.g. {@code partner_id})
 * with a filter listing the target's labels, which requires injecting an INNER join to the FK
 * target. An INNER join can change an aggregate in two independent ways, and both are measured
 * here because either one alone is disqualifying:</p>
 * <ul>
 *   <li><b>Dropping rows</b> — every source row whose FK is NULL or orphaned disappears, so every
 *       unfiltered SUM/COUNT deflates. That is {@code droppedRowCount}.</li>
 *   <li><b>Duplicating rows</b> — if the target key is not unique, a source row matching n target
 *       rows is emitted n times, so every unfiltered SUM/COUNT inflates. That is
 *       {@code duplicateTargetKeyCount}. A zero drop count says nothing about this: a non-unique
 *       target key inflates aggregates while dropping exactly zero rows.</li>
 * </ul>
 *
 * <p>The join is therefore safe to inject only when <em>both</em> counts are zero.</p>
 *
 * <p>The caller does hold metadata claiming the target key is the target's single-column primary
 * key, but that metadata comes from an annotation store and can be stale or wrong. This whole
 * endpoint exists because the feature does not trust metadata for safety-critical facts — it
 * measures them — and uniqueness is no different.</p>
 *
 * <p>Two further consequences shape this class:</p>
 * <ul>
 *   <li><b>A wrong zero is the worst failure.</b> Nothing here degrades into a count: no
 *       exception is swallowed, no missing result defaults to zero, for either field. Failures
 *       propagate to the controller's {@code @ExceptionHandler}, and wiz-services treats any
 *       non-200 as a rejection — the fail-closed outcome.</li>
 *   <li><b>Identifier validation is the security boundary.</b> This is deliberately not a
 *       {@code {sql}}-accepting endpoint; accepting SQL would create an authenticated
 *       arbitrary-SQL surface over every registered datasource to serve one caller with one
 *       fixed query shape. Identifiers come in, the statements are composed here, and anything
 *       outside the allowed character set is rejected rather than quoted or escaped.</li>
 * </ul>
 */
@Service
public class FkIntegrityService {
   public FkIntegrityService(MetadataApiService metadataService,
                             DataSourceService dataSourceService)
   {
      this.metadataService = metadataService;
      this.dataSourceService = dataSourceService;
   }

   /**
    * Measures both ways an INNER join from {@code sourceTable} to {@code targetTable} could change
    * an aggregate: rows it would drop, and target key values that would fan rows out.
    *
    * @param request   the source/target tables and key columns, as identifiers.
    * @param principal the requesting user; must hold READ on the datasource.
    * @return both counts. The join is safe to inject only when both are zero.
    *
    * @throws IllegalArgumentException if any identifier fails validation — nothing is executed.
    * @throws SecurityException        if the user lacks READ on the datasource.
    * @throws SQLException             if either query fails or returns no usable count. Never
    *                                  translated into a count; a failure of either query fails
    *                                  the whole request rather than reporting the other alone.
    */
   public FkIntegrityResponse checkIntegrity(FkIntegrityRequest request, Principal principal)
      throws Exception
   {
      if(request == null) {
         throw new IllegalArgumentException("A request body is required.");
      }

      String dsName = request.getDatasourcePath();

      if(dsName == null || dsName.isEmpty()) {
         throw new IllegalArgumentException("datasourcePath is required.");
      }

      // Validate before anything else: a rejected identifier must never reach a connection.
      // Every identifier later interpolated into SQL must pass through here. The parameterized
      // wiring test pins each of these four call sites individually — mutating the shared helper
      // only pins the rule, never the wiring of a particular field to it.
      String sourceTable = validateTableIdentifier(request.getSourceTable(), "sourceTable");
      String fkColumn = validateColumnIdentifier(request.getFkColumn(), "fkColumn");
      String targetTable = validateTableIdentifier(request.getTargetTable(), "targetTable");
      String targetKeyColumn =
         validateColumnIdentifier(request.getTargetKeyColumn(), "targetKeyColumn");

      if(!dataSourceService.checkPermission(dsName, ResourceAction.READ, principal)) {
         throw new SecurityException("Access denied to data source: " + dsName);
      }

      JDBCDataSource ds = metadataService.getJDBCDatasource(dsName);

      try(Connection conn = openConnection(ds, principal)) {
         // Both measurements share one connection so they describe the same database state.
         // THE CAST FIX. A source FK declared as text (OrangeHRM's hs_hr_employee.sal_grd_code,
         // a VARCHAR) pointing at an integer target key (ohrm_pay_grade.id) made the bare
         // `tgt.id = src.fkColumn` comparison below fail outright on Postgres ("operator does
         // not exist: integer = character varying"), which this class's own fail-closed design
         // then reports as UNESTABLISHED -- so the FK-label feature silently never offered a
         // pay-grade filter, with no error surfaced anywhere. resolveCastSide measures both
         // columns' real JDBC types and, ONLY when they are genuinely incomparable (one numeric,
         // one character), casts the NUMERIC side to text for the comparison -- never the other
         // way around, since a text-to-number cast can THROW on a non-numeric value ("N/A", a
         // code the driver won't parse) where a number-to-text cast never can.
         CastSide castSide = resolveCastSide(conn, sourceTable, fkColumn, targetTable, targetKeyColumn);
         Dialect dialect = castSide != CastSide.NONE ? resolveDialect(conn) : Dialect.DEFAULT;
         // Metadata lookups above use the raw names; the SQL below needs them quoted when the
         // database would otherwise fold them to a different case (PostgreSQL "CUSTOMERS" ->
         // customers, Oracle "Orders" -> ORDERS), the way StyleBI's own query generation does.
         String qSource = quoteIfNeeded(conn, sourceTable);
         String qFk = quoteIfNeeded(conn, fkColumn);
         String qTarget = quoteIfNeeded(conn, targetTable);
         String qTargetKey = quoteIfNeeded(conn, targetKeyColumn);
         String droppedSql = buildDroppedRowCountSql(
            qSource, qFk, qTarget, qTargetKey, castSide, dialect);
         String duplicateSql = buildDuplicateTargetKeyCountSql(qTarget, qTargetKey);

         long droppedRowCount = executeCount(conn, droppedSql);
         long duplicateTargetKeyCount = executeCount(conn, duplicateSql);

         return new FkIntegrityResponse(droppedRowCount, duplicateTargetKeyCount);
      }
   }

   /**
    * The single connection-acquisition seam, mirroring MetadataApiService. Package-private and
    * overridable so the surrounding logic is testable without a live database.
    */
   Connection openConnection(JDBCDataSource ds, Principal principal) throws Exception {
      return new JDBCHandler().getConnection(ds, principal);
   }

   /**
    * Runs one count. An absent row or a NULL count is an error, not a zero: {@code getLong}
    * returns 0 for SQL NULL, and 0 is precisely the answer that opens the gate.
    */
   private static long executeCount(Connection conn, String sql) throws SQLException {
      try(PreparedStatement stmt = conn.prepareStatement(sql);
          ResultSet rs = stmt.executeQuery())
      {
         if(!rs.next()) {
            throw new SQLException(
               "Foreign key integrity count returned no row; refusing to report zero. SQL: " + sql);
         }

         long count = rs.getLong(1);

         if(rs.wasNull()) {
            throw new SQLException(
               "Foreign key integrity count was NULL; refusing to report zero. SQL: " + sql);
         }

         return count;
      }
   }

   /**
    * Builds the drop-count statement from already-validated identifiers, with NO cast applied --
    * the shape every dialect this feature has run against until now (source and target key
    * declared the same SQL type family) needs nothing else.
    */
   static String buildDroppedRowCountSql(String sourceTable, String fkColumn,
                                         String targetTable, String targetKeyColumn)
   {
      return buildDroppedRowCountSql(
         sourceTable, fkColumn, targetTable, targetKeyColumn, CastSide.NONE, Dialect.DEFAULT);
   }

   /**
    * Builds the drop-count statement from already-validated identifiers.
    *
    * <p>Both halves of "rows an INNER join would drop" are counted: NULL foreign keys, and
    * foreign keys with no matching target row. The orphan half is a correlated subquery, so the
    * FK value is compared column-to-column and never rendered into the statement text.</p>
    *
    * <p>{@code castSide} names the side of the comparison (never both) that must be cast to
    * TEXT before the two are compared -- see {@link #resolveCastSide} for how and why. The NULL
    * check always reads the raw, uncast column: NULL-ness does not depend on type agreement.</p>
    */
   static String buildDroppedRowCountSql(String sourceTable, String fkColumn,
                                         String targetTable, String targetKeyColumn,
                                         CastSide castSide, Dialect dialect)
   {
      String fkRef = "src." + fkColumn;
      String targetKeyRef = "tgt." + targetKeyColumn;

      if(castSide == CastSide.FK) {
         fkRef = castToText(fkRef, dialect);
      }
      else if(castSide == CastSide.TARGET_KEY) {
         targetKeyRef = castToText(targetKeyRef, dialect);
      }

      return "SELECT COUNT(*) FROM " + sourceTable + " src" +
         " WHERE src." + fkColumn + " IS NULL" +
         " OR NOT EXISTS (SELECT 1 FROM " + targetTable + " tgt" +
         " WHERE " + targetKeyRef + " = " + fkRef + ")";
   }

   /** Which side of the FK/target-key comparison must be cast to TEXT before comparing. */
   enum CastSide { NONE, FK, TARGET_KEY }

   /**
    * The SQL dialects {@link #castToText} needs to special-case. {@code DEFAULT} covers every
    * dialect that accepts a bare {@code CAST(expr AS VARCHAR)} with no length (Postgres, SQL
    * Server, DB2, ...); MySQL and Oracle each need their own shape (see castToText).
    */
   enum Dialect { DEFAULT, MYSQL, ORACLE }

   /**
    * {@code CAST(expr AS <text type>)}, or the dialect's own idiom when a bare {@code CAST ...
    * VARCHAR} does not work.
    *
    * <p>MySQL's {@code CAST} rejects {@code VARCHAR} as a target (it wants {@code CHAR}).
    * Oracle's {@code CAST} requires an explicit length for a character target
    * ({@code VARCHAR2(n)}; a bare {@code VARCHAR} is a syntax error) -- rather than pick an
    * arbitrary length, {@code TO_CHAR(expr)} is Oracle's own numeric-to-text conversion and needs
    * none, and {@link #resolveCastSide} only ever calls this on the NUMERIC side (never the
    * character side), so {@code TO_CHAR} is always the right function here regardless of which
    * named side -- FK or target key -- triggered the cast.</p>
    */
   private static String castToText(String expr, Dialect dialect) {
      return switch(dialect) {
         case MYSQL -> "CAST(" + expr + " AS CHAR)";
         case ORACLE -> "TO_CHAR(" + expr + ")";
         default -> "CAST(" + expr + " AS VARCHAR)";
      };
   }

   /**
    * Best-effort: resolves both columns' real JDBC types via {@code DatabaseMetaData.getColumns}
    * and decides whether one side needs a TEXT cast to compare cleanly.
    *
    * <p>ONLY acts when confident: identical types, or either lookup failing (an un-mocked test
    * connection, a driver without column metadata support, a column the driver can't find) all
    * degrade to {@code CastSide.NONE} -- byte-identical to this feature's behavior before this
    * fix. A missed cast costs one filter control; a wrong one could throw or silently compare
    * incomparable values, so nothing here may guess.</p>
    *
    * <p>Casts the NUMERIC side, never the character side: a number-to-text cast can never throw,
    * while a text-to-number cast can (a code column holding "N/A" or something the driver can't
    * parse) -- turning a working, if unenriched, probe into a hard failure. So when the two
    * sides are genuinely incomparable, the NUMERIC one always yields.</p>
    */
   static CastSide resolveCastSide(Connection conn, String sourceTable, String fkColumn,
                                   String targetTable, String targetKeyColumn)
   {
      try {
         Integer fkType = columnJdbcType(conn, sourceTable, fkColumn);
         Integer targetType = columnJdbcType(conn, targetTable, targetKeyColumn);

         if(fkType == null || targetType == null || fkType.equals(targetType)) {
            return CastSide.NONE;
         }

         boolean fkIsText = isCharacterType(fkType);
         boolean targetIsNumeric = isNumericType(targetType);

         if(fkIsText && targetIsNumeric) {
            return CastSide.TARGET_KEY;
         }

         boolean fkIsNumeric = isNumericType(fkType);
         boolean targetIsText = isCharacterType(targetType);

         if(fkIsNumeric && targetIsText) {
            return CastSide.FK;
         }

         // Different types within the same family (INTEGER vs BIGINT, VARCHAR vs CHAR, ...) --
         // every dialect this feature runs against already compares those directly.
         return CastSide.NONE;
      }
      catch(Exception e) {
         return CastSide.NONE;
      }
   }

   /**
    * The JDBC {@code java.sql.Types} code for one column, or {@code null} when it cannot be
    * established (no metadata, column not found, driver quirk) -- never a guessed default.
    */
   private static Integer columnJdbcType(Connection conn, String tableIdentifier, String column)
      throws SQLException
   {
      String schema = null;
      String table = tableIdentifier;
      int dot = tableIdentifier.indexOf('.');

      if(dot >= 0) {
         schema = tableIdentifier.substring(0, dot);
         table = tableIdentifier.substring(dot + 1);
      }

      DatabaseMetaData meta = conn.getMetaData();

      if(meta == null) {
         return null;
      }

      try(ResultSet rs = meta.getColumns(conn.getCatalog(), schema, table, column)) {
         if(rs != null && rs.next()) {
            int type = rs.getInt("DATA_TYPE");
            return rs.wasNull() ? null : type;
         }
      }

      return null;
   }

   private static boolean isCharacterType(int jdbcType) {
      switch(jdbcType) {
         case Types.CHAR:
         case Types.VARCHAR:
         case Types.LONGVARCHAR:
         case Types.NCHAR:
         case Types.NVARCHAR:
         case Types.LONGNVARCHAR:
            return true;
         default:
            return false;
      }
   }

   private static boolean isNumericType(int jdbcType) {
      switch(jdbcType) {
         case Types.TINYINT:
         case Types.SMALLINT:
         case Types.INTEGER:
         case Types.BIGINT:
         case Types.FLOAT:
         case Types.REAL:
         case Types.DOUBLE:
         case Types.NUMERIC:
         case Types.DECIMAL:
            return true;
         default:
            return false;
      }
   }

   /**
    * Best-effort dialect sniff for {@link #castToText}. Any failure (or an unrecognized product
    * name) degrades to {@code Dialect.DEFAULT} -- the bare {@code CAST ... VARCHAR} shape that
    * was this feature's only behavior before dialect-awareness existed.
    */
   private static Dialect resolveDialect(Connection conn) {
      try {
         DatabaseMetaData meta = conn.getMetaData();
         String product = meta != null ? meta.getDatabaseProductName() : null;

         if(product == null) {
            return Dialect.DEFAULT;
         }

         String lower = product.toLowerCase();

         if(lower.contains("mysql")) {
            return Dialect.MYSQL;
         }
         if(lower.contains("oracle")) {
            return Dialect.ORACLE;
         }

         return Dialect.DEFAULT;
      }
      catch(Exception e) {
         return Dialect.DEFAULT;
      }
   }

   /**
    * Quotes each dot-separated segment of an already validated identifier when the database folds
    * unquoted names to a case other than the one given, so the name keeps resolving to the object
    * the metadata reported. Identifiers that fold to themselves are left bare, so lower-case names
    * on a lower-folding database and mixed-case databases such as MySQL are unchanged.
    */
   static String quoteIfNeeded(Connection conn, String identifier) throws SQLException {
      DatabaseMetaData meta = conn.getMetaData();

      if(meta == null) {
         return identifier;
      }

      String quote = meta.getIdentifierQuoteString();

      if(quote == null || quote.isBlank()) {
         return identifier;
      }

      boolean foldsLower = meta.storesLowerCaseIdentifiers();
      boolean foldsUpper = meta.storesUpperCaseIdentifiers();
      String[] segments = identifier.split("\\.", -1);

      for(int i = 0; i < segments.length; i++) {
         String seg = segments[i];

         if((foldsLower && !seg.equals(seg.toLowerCase())) ||
            (foldsUpper && !seg.equals(seg.toUpperCase())))
         {
            segments[i] = quote + seg + quote;
         }
      }

      return String.join(".", segments);
   }

   /**
    * Builds the duplicate-key statement from already-validated identifiers: how many target key
    * values occur more than once. Any non-zero result means the join would fan rows out and
    * inflate aggregates, no matter how many rows it drops.
    *
    * <p>NULL target keys are not excluded from the grouping. A NULL key can never match a source
    * FK, so it cannot in fact duplicate anything — counting repeated NULLs as duplicates is
    * therefore conservative, which is the correct direction for a gate whose dangerous failure
    * mode is wrongly allowing the join.</p>
    */
   static String buildDuplicateTargetKeyCountSql(String targetTable, String targetKeyColumn) {
      return "SELECT COUNT(*) FROM (SELECT " + targetKeyColumn + " FROM " + targetTable +
         " GROUP BY " + targetKeyColumn + " HAVING COUNT(*) > 1) d";
   }

   /**
    * Validates a table name: at most two dot-separated segments (schema.table).
    */
   static String validateTableIdentifier(String identifier, String field) {
      return validateIdentifier(identifier, field, 2);
   }

   /**
    * Validates a column name: exactly one segment. A dot in a column name is a rejection, not a
    * qualification — the statements qualify columns themselves via their {@code src}/{@code tgt}
    * aliases.
    */
   static String validateColumnIdentifier(String identifier, String field) {
      return validateIdentifier(identifier, field, 1);
   }

   private static String validateIdentifier(String identifier, String field, int maxSegments) {
      if(identifier == null || identifier.isEmpty()) {
         throw new IllegalArgumentException(field + " is required.");
      }

      // A -1 limit keeps trailing empty segments, so "sale_order." splits to ["sale_order", ""]
      // and is rejected instead of slipping through with a dangling dot.
      String[] segments = identifier.split("\\.", -1);

      if(segments.length > maxSegments) {
         throw new IllegalArgumentException(
            field + " must have at most " + maxSegments + " name segment" +
            (maxSegments == 1 ? "" : "s") + ": '" + identifier + "'.");
      }

      for(String segment : segments) {
         if(!IDENTIFIER.matcher(segment).matches()) {
            throw new IllegalArgumentException(
               field + " is not a valid identifier: '" + identifier + "'. Each name segment must " +
               "match " + IDENTIFIER.pattern() + ".");
         }
      }

      return identifier;
   }

   /**
    * The whole security boundary of this feature. Anything outside this set is refused; no
    * attempt is made to quote or escape a rejected name into safety.
    */
   private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");

   private final MetadataApiService metadataService;
   private final DataSourceService dataSourceService;
}
