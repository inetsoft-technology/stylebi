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
package inetsoft.uql.jdbc.util;

import inetsoft.analytic.composition.ViewsheetEngine;
import inetsoft.report.internal.Util;
import inetsoft.uql.erm.vpm.VpmProcessor;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.Organization;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.erm.XDataModel;
import inetsoft.uql.erm.XPartition;
import inetsoft.uql.erm.XPartition.PartitionTable;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.util.*;
import inetsoft.web.admin.content.database.*;
import inetsoft.web.admin.content.database.types.*;
import inetsoft.web.composer.model.ws.BasicSQLQueryModel;
import inetsoft.web.composer.model.ws.SQLQueryDialogModel;
import inetsoft.web.portal.controller.database.QueryGraphModelService;
import inetsoft.web.portal.model.database.*;

import java.awt.*;
import java.security.Principal;
import java.sql.Statement;
import java.util.List;
import java.util.*;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JDBC utility functions.
 *
 * @version 5.1, 9/20/2003
 * @author InetSoft Technology Corp
 */
public class JDBCUtil {
   /**
    * Get the uppercase name.
    * @param tnode the specified table node.
    * @param name the specified table name.
    * @param sql the specified uniform sql.
    * @return the uppercase name.
    */
   private static String getUpperCaseName(XNode tnode, String name,
                                          UniformSQL sql) {
      String catalog = (String) tnode.getAttribute("catalog");
      StringBuilder sb = new StringBuilder();
      String separator = (String) tnode.getAttribute("catalogSep");
      separator = separator == null ? "." : separator;
      SQLHelper helper = SQLHelper.getSQLHelper(sql);

      if(catalog != null && name.startsWith(catalog + separator)) {
         if(XUtil.isSpecial(catalog, helper)) {
            sb.append(catalog);
         }
         else {
            sb.append(catalog.toUpperCase());
         }

         sb.append(separator);
         name = name.substring(catalog.length() + 1);
      }

      String schema = (String) tnode.getAttribute("schema");

      if(schema != null && name.startsWith(schema + ".")) {
         if(XUtil.isSpecial(schema, helper)) {
            sb.append(schema);
         }
         else {
            sb.append(schema.toUpperCase());
         }

         sb.append(".");
         name = name.substring(schema.length() + 1);
      }

      if(XUtil.isSpecialName(name, true, helper)) {
         sb.append(name);
      }
      else {
         sb.append(name.toUpperCase());
      }

      return sb.toString();
   }

   /**
    * Fix the xselection in the UniformSQL by connecting the database.
    */
   public static void fixUniformSQLSelection(SQLDefinition osql, SQLDefinition nsql) {
      if(osql == null || nsql == null) {
         return;
      }

      XSelection osel = osql.getSelection();
      XSelection nsel = nsql.getSelection();

      for(int i = 0; i < osel.getColumnCount(); i++) {
         String column = osel.getColumn(i);
         String alias = osel.getAlias(i);
         XMetaInfo meta = osel.getXMetaInfo(i);
         String col = alias != null ? alias : column;

         int idx = nsel.indexOfColumn(col);
         nsel.setXMetaInfo(idx, meta);
      }
   }

   /**
    * Fix the information in the UniformSQL by connecting the database.
    */
   public static void fixUniformSQLInfo(UniformSQL sql, XRepository repository,
                                        Object session, JDBCDataSource xds)
      throws Exception
   {
      fixUniformSQLInfo(sql, repository, session, xds, null);
   }

   /**
    * Fix the information in the UniformSQL by connecting the database.
    */
   public static void fixUniformSQLInfo(UniformSQL sql, XRepository repository, Object session,
                                        JDBCDataSource xds, Principal principal)
      throws Exception
   {
      fixUniformSQLInfo(sql, repository, session, xds, principal, false);
   }

   /**
    * Fix the information in the UniformSQL by connecting the database.
    * @param refetchEmpty <tt>true</tt> to not trust an empty column list cached for a table
    *                     a wildcard of the selection covers, it is fetched again once, e.g.
    *                     the table didn't exist when the list was cached (Bug #78384).
    */
   public static void fixUniformSQLInfo(UniformSQL sql, XRepository repository, Object session,
                                        JDBCDataSource xds, Principal principal,
                                        boolean refetchEmpty)
      throws Exception
   {
      // set to false as soon as a wildcard is found unexpandable, so a later step that throws
      // doesn't lose it
      boolean[] expanded = { true };

      try {
         fixUniformSQLInfo0(sql, repository, session, xds, principal, expanded, refetchEmpty);
      }
      finally {
         // the record is only for the metadata step that follows the parse
         sql.clearParsedUnquotedSegments();

         // Bug #77617, a wildcard whose table columns are unknown, or whose qualifier isn't a
         // table of the query, is not expanded, so the selection doesn't hold the columns of the
         // sql. The sql runs as written and is never regenerated from the selection (merge, vpm
         // and the cache normalizer check the parse). Vpm can't narrow a wildcard of a table.
         int result = sql.getParseResult();
         boolean wildcardUnresolved = (!expanded[0] || hasWildcard(sql)) && sql.hasSQLString() &&
            (result == UniformSQL.PARSE_SUCCESS || result == UniformSQL.PARSE_PARTIALLY);

         if(wildcardUnresolved) {
            LOG.debug("The columns of a wildcard are unknown, the sql is not parsed: {}",
                      sql.getSQLString());
            sql.setParseResult(UniformSQL.PARSE_FAILED);
            // as an unexpandable wildcard, it isn't kept for a regeneration to write
            removeWildcards(sql);
         }

         // Bug #80023, distinguish this case from a genuine grammar parse failure for the
         // two callers that need to pick a user-facing message; doesn't change parseResult
         sql.setWildcardUnresolved(wildcardUnresolved);
      }
   }

   /**
    * Remove the wildcards left in the selection of a sql and of its derived tables.
    */
   private static void removeWildcards(UniformSQL sql) {
      XSelection selection = sql.getSelection();

      for(int i = selection.getColumnCount() - 1; i >= 0; i--) {
         String path = selection.getColumn(i);

         if(path != null && (path.equals("*") || path.endsWith(".*"))) {
            selection.removeColumn(i);
         }
      }

      for(int i = 0; i < sql.getTableCount(); i++) {
         Object name = sql.getSelectTable(i).getName();

         if(name instanceof UniformSQL) {
            removeWildcards((UniformSQL) name);
         }
      }
   }

   /**
    * Bug #78383, re-parse a stored sql whose selection still holds a wildcard of a table (e.g.
    * saved before #77617), from its sql string, the way the sql dialog parses it, and run the
    * metadata step on it, so the wildcard is expanded to the columns of its table. A wildcard
    * that still can't be expanded fails the parse (see fixUniformSQLInfo).
    * <p>
    * The parse runs on a copy, which the caller puts in place of the stored sql. The stored sql
    * isn't changed, as it may be shared (e.g. cloned for an execution meanwhile), and a parse in
    * place leaves it without its sql string until the parser thread is done.
    * @return the re-parsed sql, or <tt>null</tt> if the sql is not a parsed sql with a sql string
    * and a wildcard in its selection, or the parse didn't end.
    */
   public static UniformSQL reparseStoredWildcard(UniformSQL sql, XRepository repository,
                                                  Object session, JDBCDataSource xds)
   {
      return reparseStoredWildcard(sql, repository, session, xds, REPARSE_TIMEOUT);
   }

   /**
    * Re-parse a stored sql whose selection still holds a wildcard of a table, waiting at most
    * the given time for the parser thread.
    * @param timeout the longest wait for the parse, in milliseconds.
    * @see #reparseStoredWildcard(UniformSQL, XRepository, Object, JDBCDataSource)
    */
   public static UniformSQL reparseStoredWildcard(UniformSQL sql, XRepository repository,
                                                  Object session, JDBCDataSource xds,
                                                  long timeout)
   {
      if(xds == null || !hasStoredWildcard(sql)) {
         return null;
      }

      UniformSQL nsql = sql.clone();

      if(nsql == null) {
         return null;
      }

      String text = nsql.getSQLString();
      nsql.setDataSource(xds);

      try {
         // the parser thread sets the sql string and notifies the sql when it's done
         synchronized(nsql) {
            nsql.setSQLString(text, true);
            long end = System.currentTimeMillis() + timeout;

            while(!nsql.hasSQLString()) {
               long wait = end - System.currentTimeMillis();

               if(wait <= 0) {
                  LOG.warn("The sql with a wildcard is not parsed again in time: {}", text);
                  return null;
               }

               nsql.wait(wait);
            }
         }

         // a wildcard of a derived table is expanded to the qualified names of the columns of
         // the derived table (e.g. d.c.CITY), which are written as one identifier. The stored
         // sql of such a wildcard ran as written, it's failed instead of parsed again
         if(hasDerivedTableWildcard(nsql)) {
            LOG.debug("The wildcard of a derived table is not parsed again: {}", text);
            return failStoredWildcard(sql);
         }

         fixUniformSQLInfo(nsql, repository, session, xds);
         // keep the meta info of the columns selected explicitly
         fixUniformSQLSelection(sql, nsql);
      }
      catch(InterruptedException ex) {
         Thread.currentThread().interrupt();
         return null;
      }
      catch(Exception ex) {
         LOG.debug("Failed to parse the sql with a wildcard again: {}", text, ex);
         return null;
      }

      return nsql;
   }

   /**
    * Check if a wildcard of the selection of a sql, or of a derived table, selects the columns
    * of a derived table: its qualifier is the alias of a derived table, or it's a bare wildcard
    * and a derived table is in the from clause.
    */
   private static boolean hasDerivedTableWildcard(UniformSQL sql) {
      Set<String> derived = new HashSet<>();

      for(int i = 0; i < sql.getTableCount(); i++) {
         SelectTable table = sql.getSelectTable(i);

         if(table.getName() instanceof UniformSQL) {
            if(hasDerivedTableWildcard((UniformSQL) table.getName())) {
               return true;
            }

            derived.add(unquoteIdentifier(table.getAlias()));
         }
      }

      if(derived.isEmpty()) {
         return false;
      }

      XSelection selection = sql.getSelection();

      for(int i = 0; i < selection.getColumnCount(); i++) {
         String path = selection.getColumn(i);

         if("*".equals(path) || path != null && path.endsWith(".*") &&
            derived.contains(unquoteIdentifier(path.substring(0, path.length() - 2))))
         {
            return true;
         }
      }

      return false;
   }

   // the identifier without its quotes, in lower case, to compare a qualifier with an alias
   private static String unquoteIdentifier(String name) {
      return name == null ? "" : name.replaceAll("[\"`\\[\\]]", "").toLowerCase();
   }

   /**
    * Bug #78383, a copy of a stored sql whose selection still holds a wildcard of a table, with
    * its parse failed and the wildcard removed, as the metadata step does with a wildcard it
    * can't expand (#77617). It's used in place of the stored sql when the sql can't be parsed
    * again, so the sql runs as written and vpm refuses it instead of regenerating the wildcard.
    * @return the failed copy, or <tt>null</tt> if the sql doesn't hold such a wildcard.
    */
   public static UniformSQL failStoredWildcard(UniformSQL sql) {
      if(!hasStoredWildcard(sql)) {
         return null;
      }

      UniformSQL nsql = sql.clone();

      if(nsql != null) {
         nsql.setParseResult(UniformSQL.PARSE_FAILED);
         removeWildcards(nsql);
      }

      return nsql;
   }

   /**
    * Check if a parsed sql with a sql string still holds a wildcard of a table in its selection,
    * or in the selection of a derived table, so reparseStoredWildcard parses it again.
    */
   public static boolean hasStoredWildcard(UniformSQL sql) {
      return sql != null && sql.isParseSQL() && sql.hasSQLString() &&
         sql.getParseResult() == UniformSQL.PARSE_SUCCESS && hasWildcard(sql);
   }

   /**
    * Check if a wildcard is left in the selection of a sql or of its derived tables.
    */
   public static boolean hasWildcard(UniformSQL sql) {
      if(UniformSQL.hasWildcard(sql.getSelection())) {
         return true;
      }

      for(int i = 0; i < sql.getTableCount(); i++) {
         Object name = sql.getSelectTable(i).getName();

         if(name instanceof UniformSQL && hasWildcard((UniformSQL) name)) {
            return true;
         }
      }

      return false;
   }

   /**
    * @param expanded set to <tt>false</tt> if a wildcard of the selection, or of a derived
    *                 table, could not be expanded because the columns of its table are unknown.
    * @param refetchEmpty <tt>true</tt> to fetch an empty column list again for the tables of
    *                     a selection with a wildcard.
    */
   private static void fixUniformSQLInfo0(UniformSQL sql, XRepository repository,
                                          Object session, JDBCDataSource xds,
                                          Principal principal, boolean[] expanded,
                                          boolean refetchEmpty)
      throws Exception
   {
      synchronized(sql) {
         if(sql.getTableCount() <= 0 || sql.getFieldList().length > 0) {
            fixSelectionInfo(sql);
            sql.syncTable();
            return;
         }
      }

      // for oracle, table name should be in upper case
      // @comment davidd 2008-01-09
      // Oracle supports lowercase names when quoted
      // ie. select * from "lowercaseTable"
      // Discussed with larryl, deemed not critical
      XNode mtype = new XNode();
      mtype.setAttribute("type", "DBPROPERTIES");
      XNode root = repository.getMetaData(session, xds, mtype, true, null);
      String datasourceType = Config.getConfig().getJDBCType(xds.getDriver());

      if(datasourceType.equalsIgnoreCase("oracle")) {
         SelectTable[] tables = sql.getSelectTable();
         sql.removeAllTables();

         for(int i = 0; i < tables.length; i++) {
            String alias = tables[i].getAlias();
            Object name = tables[i].getName();
            Point loc = tables[i].getLocation();
            Point scroll = tables[i].getScrollLocation();

            if(!(name instanceof String)) {
               sql.addTable(alias, name, loc, scroll);
               continue;
            }

            // a name written with quoted segments keeps its case (#77569)
            if(tables[i].getQuotedSegments() != null) {
               sql.addTable(tables[i]);
               continue;
            }

            XNode tnode = SQLTypes.getSQLTypes(xds).getQualifiedTableNode(
               name.toString(),
               "true".equals(root.getAttribute("hasCatalog")),
               "true".equals(root.getAttribute("hasSchema")),
               (String) root.getAttribute("catalogSep"), xds,
               tables[i].getCatalog(), tables[i].getSchema());
            name = getUpperCaseName(tnode, name.toString(), sql);
            SelectTable ntable = sql.addTable(alias, name, loc, scroll);

            // table already exists
            if(ntable == null) {
               continue;
            }

            ntable.setCatalog(tables[i].getCatalog());
            ntable.setSchema(tables[i].getSchema());
         }
      }

      // the aliases of the tables whose columns are known from the metadata, not from the
      // field list: a table whose columns are all vpm hidden has no fields but is known
      Set<String> known = new HashSet<>();
      // only a wildcard needs all the columns of a table
      boolean wildcard = UniformSQL.hasWildcard(sql.getSelection());

      // add XFields
      try {
         for(int i = 0; i < sql.getTableCount(); i++) {
            String alias = sql.getTableAlias(i);
            Object name = sql.getTableName(alias);
            SelectTable stable = sql.getSelectTable(i);
            XNode table;

            if(name instanceof UniformSQL) {
               UniformSQL sql1 = (UniformSQL) name;
               // the parser records the names of a derived table in the outer query
               sql1.addParsedUnquotedSegments(sql.getParsedUnquotedSegments());

               // an unexpanded wildcard of the derived table leaves its select list short, and
               // so the fields of this query
               try {
                  fixUniformSQLInfo0(sql1, repository, session, xds, null, expanded,
                                     refetchEmpty);
               }
               finally {
                  sql1.clearParsedUnquotedSegments();
               }

               known.add(alias);
               XSelection xSelects = sql1.getSelection();

               for(int j = 0; j < xSelects.getColumnCount(); j++) {
                  String calias = xSelects.getAlias(j);
                  String cname = xSelects.getColumn(j);

                  if(calias != null && calias.length() > 0 && !calias.equals(cname)) {
                     cname = calias;
                  }

                  cname = XUtil.getSubQueryColumn(cname, sql1, null);
                  sql.addField(new XField(null, cname, alias));
               }
            }
            else {
               SQLTypes sqlTypes = SQLTypes.getSQLTypes(xds);
               XNode qualified = sqlTypes.getQualifiedTableNode(
                  name.toString(),
                  "true".equals(root.getAttribute("hasCatalog")),
                  "true".equals(root.getAttribute("hasSchema")),
                  (String) root.getAttribute("catalogSep"), xds,
                  stable.getCatalog(), stable.getSchema());
               // a name written with more qualifiers than the table name option expects
               // (Bug #78466)
               XNode written = stable.getCatalog() == null && stable.getSchema() == null ?
                  sqlTypes.getWrittenTableNode(name.toString(), root, xds) : null;
               table = written != null ? written : qualified;
               table.setAttribute("supportCatalog", root.getAttribute("supportCatalog"));
               XTypeNode cols = getTableColumns(table, repository, session, xds,
                                                refetchEmpty && wildcard);

               // a dotted table name stored unquoted is one name, as before
               if(cols.getChildCount() == 0 && written != null) {
                  table = qualified;
                  table.setAttribute("supportCatalog", root.getAttribute("supportCatalog"));
                  cols = getTableColumns(table, repository, session, xds,
                                         refetchEmpty && wildcard);
               }

               String sourceName = sqlTypes.getQualifiedName(table, xds);
               String dataSourceName = sql.getDataSource() != null ?
                  sql.getDataSource().getFullName() : null;
               BiFunction<String, String, Boolean> vpmHiddenCols = VpmProcessor.getInstance()
                  .getHiddenColumnsSelector(
                     new String[] { sourceName }, new String[0], dataSourceName,
                     null, null, principal);

               if(cols.getChildCount() > 0) {
                  known.add(alias);
               }

               for(int j = 0; j < cols.getChildCount(); j++) {
                  XTypeNode colnode = (XTypeNode) cols.getChild(j);
                  String cname = colnode.getName();

                  if(vpmHiddenCols.apply(sourceName, cname)) {
                     continue;
                  }

                  XField field = new XField(cname, cname, alias, colnode.getType());
                  sql.addField(field);
               }
            }
         }
      }
      catch(Exception e) {
         String msg = e.getMessage() +
            " -- this may be a result of one of the following;\n" +
            "1. You are using a Microsoft Access datasource that is " +
            "configured to require a login.\n2. The wrong ODB driver is " +
            "installed for your database.\n3. The network connection has " +
            "been terminated.\n4. The database is no longer running.";
         LOG.error(msg, e);
      }

      generateXFieldsFromSelection(sql);

      // fix selection info
      fixSelectionInfo(sql);

      // expand "*"
      if(!expandAsterisk(sql, known)) {
         expanded[0] = false;
      }

      fixWhereInfo(sql);
      sql.syncTable();
   }

   /**
    * Clear the table meta cache.
    */
   public static void clearTableMeta() {
      tablemeta.clear();
   }

   /**
    * Get the table columns description.
    */
   public static XTypeNode getTableColumns(XNode table, XRepository repository,
                  Object session, XDataSource xds)
      throws Exception
   {
      return getTableColumns(table, repository, session, xds, false);
   }

   /**
    * Get the table columns description.
    * @param refetchEmpty <tt>true</tt> to not trust an empty column list cached for the table,
    *                     here or by the repository (in memory and on disk). The table may not
    *                     have existed when it was cached, so it is fetched again from the
    *                     database (Bug #78384).
    */
   public static XTypeNode getTableColumns(XNode table, XRepository repository,
                                           Object session, XDataSource xds,
                                           boolean refetchEmpty)
      throws Exception
   {
      String key = xds.getFullName();

      if(xds instanceof JDBCDataSource &&
         ((JDBCDataSource) xds).getBaseDatasource() != null)
      {
         key = ((JDBCDataSource) xds).getBaseDatasource().getFullName() +
            "__" + key;
      }

      Pair p1 = new Pair(table, key);
      XTypeNode cols = (XTypeNode) tablemeta.get(p1);

      if(cols == null || refetchEmpty && cols.getChildCount() == 0) {
         cols = getResultColumns(repository.getMetaData(session, xds, table, true, null));

         if(refetchEmpty && cols.getChildCount() == 0) {
            XNode mtype = (XNode) table.clone();
            mtype.setAttribute(XUtil.REFRESH_META_DATA, "true");
            cols = getResultColumns(repository.getMetaData(session, xds, mtype, true, null));
         }

         tablemeta.put(p1, cols);
      }

      return cols;
   }

   /**
    * Get the columns of the table meta data, an empty node if there is none.
    */
   private static XTypeNode getResultColumns(XNode meta) {
      XTypeNode cols = null;

      if(meta instanceof XTypeNode) {
         XNode thisResult = meta.getNode("this.Result");
         cols = thisResult instanceof XTypeNode ? (XTypeNode) thisResult : null;
      }

      return cols == null ? new XTypeNode() : cols;
   }

   /**
    * Generate the XFields from the selection.
    * This function is called after the XFields from selected tables already
    * generated, so table and column information can be retrieved.
    */
   private static void generateXFieldsFromSelection(UniformSQL sql) {
      XSelection select = sql.getSelection();

      for(int i = 0; i < select.getColumnCount(); i++) {
         String path = select.getColumn(i);
         XField field = getColumnField(sql, path, false);

         if(field == null && !path.endsWith("*") &&
            !path.equals(select.getAlias(i)))
         {
            // is expression not exists in field list and have alias
            field = new XField(select.getAlias(i), path, "",
                               select.getType(path));
            sql.addField(field);
         }
         else if(field != null) {
            field.setAlias(select.getAlias(i));
         }
      }
   }

   /**
    * Fix some selection info like full path, type which may not come from the
    * parser.
    */
   public static void fixSelectionInfo(UniformSQL sql) {
      JDBCSelection xselect = (JDBCSelection) sql.getSelection();

      for(int i = 0; i < xselect.getColumnCount(); i++) {
         String path = xselect.getColumn(i);
         String alias = xselect.getAlias(i);

         // the flag of this column, which stays at its position (Bug #77573)
         boolean quoted = xselect.isQuoted(i);
         String fp = getFullPathOf(sql, path, quoted);

         if(fp != null) {
            path = fp;
         }

         // the field of the column getFullPathOf resolved, of its type
         XField field = getColumnField(sql, path, quoted);

         if(field != null && field.getTable().length() > 0) {
            // the same column qualified by its table, it keeps its quoting
            xselect.renameColumn(i, path);
            xselect.setAlias(i, alias);
            xselect.setTable(path, field.getTable());

            // get type
            if(xselect.getType(path) == null) {
               xselect.setType(path, field.getType());
            }
         }
      }
   }

   /**
    * Get full path of column.
    * @param sql Uniform SQL object
    * @param path column name
    */
   public static String getFullPathOf(UniformSQL sql, String path) {
      return getFullPathOf(sql, path, false);
   }

   /**
    * Get full path of column.
    * @param sql Uniform SQL object
    * @param path column name
    * @param quoted <tt>true</tt> if the column was written as a quoted identifier
    *               ("MixedCase" or t."MixedCase"), its case is only changed if no column has
    *               the same case.
    */
   public static String getFullPathOf(UniformSQL sql, String path, boolean quoted) {
      String res = null;
      int idx = path.lastIndexOf('.');
      String table, col;

      if(idx > 0) {
         table = path.substring(0, idx);
         int tableIdx = sql.getTableIndex(table);

         if(tableIdx < 0) {
            // is not a column
            return null;
         }

         String newTable = sql.getTableAlias(tableIdx);

         if(!newTable.equals(table)) {
            // format table case
            table = newTable;
         }

         col = path.substring(idx + 1);
      }
      else {
         table = sql.findTableForColumn(path);

         if(table.length() == 0) {  // is not a column from table
            return null;
         }

         col = path;
      }

      res = table + "." + col;
      XField field = getColumnField(sql, res, quoted);

      if(field != null && field.getTable().length() > 0) {
         if(!field.getName().equals(col)) {
            // format column case
            res = table + "." + field.getName();
         }
      }

      return res;
   }

   /**
    * Get the field of a column path. A case-sensitive helper whose database folds unquoted
    * names to one case stores the exact name of a column, so the field of that case is
    * preferred over one that only matches ignoring case, and a column segment written
    * unquoted in the sql parsed last is matched in the folded case (Bug #77643).
    * @param quoted <tt>true</tt> if the column was written as a quoted identifier.
    */
   private static XField getColumnField(UniformSQL sql, String path, boolean quoted) {
      SQLHelper.IdentifierCase fold = sql.getSQLHelper().getIdentifierCase();

      if(fold == SQLHelper.IdentifierCase.UNKNOWN) {
         return sql.getFieldByPath(path, quoted);
      }

      int idx = path.lastIndexOf('.');
      String col = path.substring(idx + 1);

      // stored with the quotes of the helper ("MixedCase")
      if(col.length() > 2 && sql.isParsedUnquotedSegment(col)) {
         String quote = col.substring(0, 1);
         path = path.substring(0, idx + 1) + quote +
            fold.fold(col.substring(1, col.length() - 1)) + quote;
      }

      return sql.getFieldByPath(path, true);
   }

   /**
    * Expand "*" in the selection with the columns of the field list.
    */
   public static void expandAsterisk(UniformSQL sql) {
      Set<String> known = new HashSet<>();

      for(int i = 0; i < sql.getTableCount(); i++) {
         known.add(sql.getTableAlias(i));
      }

      expandAsterisk(sql, known);
   }

   /**
    * Expand "*" in the selection. Every column of the expansion is added at the position of
    * the wildcard, also a column the selection has elsewhere, so the selection keeps the
    * columns of the sql in their order (Bug #77617).
    * @param known the aliases of the tables whose columns are known.
    * @return <tt>false</tt> if a wildcard covers a table whose columns are unknown, it is
    * not expanded.
    */
   private static boolean expandAsterisk(UniformSQL sql, Set<String> known) {
      JDBCSelection select = (JDBCSelection) sql.getSelection();
      JDBCSelection newSelect = new JDBCSelection();
      boolean expanded = true;

      for(int i = 0; i < select.getColumnCount(); i++) {
         String path = select.getColumn(i);

         if(path.equals("*")) {
            for(int j = 0; j < sql.getTableCount(); j++) {
               expanded &= known.contains(sql.getTableAlias(j));
            }

            XField[] fields = sql.getFieldList();

            for(int j = 0; j < fields.length; j++) {
               String table = fields[j].getTable();

               if(table.length() > 0) {
                  path = table + "." + fields[j].getName();
                  newSelect.addColumn(path);
                  newSelect.setType(path, fields[j].getType());
                  newSelect.setTable(path, table);
               }
            }

            continue;
         }
         else if(path.endsWith(".*")) {
            String table = path.substring(0, path.length() - 2);

            int tidx = sql.getTableIndex(table);

            // a quoted alias ("x" for x), or the bare name of the one unaliased
            // schema-qualified table it names (t for public.t), is the table it refers to.
            // A wildcard of a table left in the selection would be regenerated as is, and
            // vpm can't remove a hidden column from it (Bug #77617)
            if(tidx < 0) {
               tidx = sql.getJoinTableIndex(table);
               table = tidx >= 0 ? sql.getTableAlias(tidx) : table;
            }

            if(tidx >= 0) {
               expanded &= known.contains(sql.getTableAlias(tidx));
               XField[] fields = sql.getFieldList();

               for(int j = 0; j < fields.length; j++) {
                  if(table.equalsIgnoreCase(fields[j].getTable())) {
                     path = fields[j].getTable() + "." + fields[j].getName();
                     newSelect.addColumn(path);
                     newSelect.setType(path, fields[j].getType());
                     newSelect.setTable(path, table);
                  }
               }

               continue;
            }
         }

         newSelect.addColumn(path);

         int aidx = newSelect.getColumnCount() - 1;
         newSelect.setAlias(aidx, select.getAlias(i));
         newSelect.setType(path, select.getType(path));
         newSelect.setDescription(path, select.getDescription(path));
         newSelect.setTable(path, select.getTable(path));
         newSelect.copyQuoted(aidx, select, i);
         newSelect.setQuotedAggregate(aidx, select.getQuotedAggregate(i));
         newSelect.setXMetaInfo(aidx, select.getXMetaInfo(i));
         newSelect.setExpression(aidx, select.isExpression(i));
      }

      sql.setSelection(newSelect);
      return expanded;
   }

   /**
    * Fix the info in Where clause of UniformSQL.
    */
   public static void fixWhereInfo(UniformSQL sql) {
      XJoin[] joins = sql.getJoins();

      if(joins != null) {
         HashSet<XJoin> hash = new HashSet<>();

         for(int i = 0; i < joins.length; i++) {
            hash.add(joins[i]);
         }

         sql.setWhere(fixFakeJoins(sql, sql.getWhere(), hash));
      }
   }

   /**
    * Normalize an expression.
    */
   private static void normalizeExpression(XExpression exp, UniformSQL sql) {
      String ex1 = exp.toString();
      String fullPath1 = getFullPathOf(sql, ex1, exp.isQuotedField());

      if(fullPath1 != null) {
         String type = sql.isTableColumn(fullPath1) ? XExpression.FIELD :
            exp.getType();
         exp.setValue(fullPath1, type);
      }
   }

   /**
    * Change all fake joins to XBinaryCondition.
    */
   private static XFilterNode fixFakeJoins(UniformSQL sql, XFilterNode root,
                                           HashSet<XJoin> hash) {
      if(root instanceof XSet) {
         for(int i = 0; i < ((XSet) root).getChildCount(); i++) {
            XFilterNode node = (XFilterNode) root.getChild(i);
            root.setChild(i, fixFakeJoins(sql, node, hash));
         }
      }
      else if(root instanceof XJoin && !hash.contains(root)) {
         XBinaryCondition newNode = new XBinaryCondition(
            ((XJoin) root).getExpression1(),
            ((XJoin) root).getExpression2(), ((XJoin) root).getOp());

         newNode.setName(root.getName());
         // keep the negation, e.g. "a.k = 1 or not (a.id = b.k)"
         newNode.setIsNot(root.isIsNot());
         fixFakeJoins(sql, newNode, hash);
         return newNode;
      }
      else if(root instanceof XUnaryCondition) {
         XExpression exp1 = ((XUnaryCondition) root).getExpression1();
         normalizeExpression(exp1, sql);
      }
      else if(root instanceof XBinaryCondition) {
         XExpression exp1 = ((XBinaryCondition) root).getExpression1();
         normalizeExpression(exp1, sql);
         XExpression exp2 = ((XBinaryCondition) root).getExpression2();
         normalizeExpression(exp2, sql);
      }
      else if(root instanceof XTrinaryCondition) {
         XExpression exp1 = ((XTrinaryCondition) root).getExpression1();
         normalizeExpression(exp1, sql);
         XExpression exp2 = ((XTrinaryCondition) root).getExpression2();
         normalizeExpression(exp2, sql);
         XExpression exp3 = ((XTrinaryCondition) root).getExpression3();
         normalizeExpression(exp3, sql);
      }

      return root;
   }

   /**
    * Get all the tables referenced in the condition.
    */
   public static Set<String> getTables(XFilterNode root) {
      // @by larryl, use ordered set so the order is deterministic
      Set<String> tables = new OrderedSet<>();
      getTables0(root, tables);

      return tables;
   }

   private static void getTables0(XFilterNode root, Set<String> tables) {
      if(root instanceof XBinaryCondition) {
         XBinaryCondition cond = (XBinaryCondition) root;

         getTable(cond.getExpression1(), tables);
         getTable(cond.getExpression2(), tables);
      }
      else if(root instanceof XTrinaryCondition) {
         XTrinaryCondition cond = (XTrinaryCondition) root;

         getTable(cond.getExpression1(), tables);
         getTable(cond.getExpression2(), tables);
         getTable(cond.getExpression3(), tables);
      }
      else if(root instanceof XUnaryCondition) {
         XUnaryCondition cond = (XUnaryCondition) root;

         getTable(cond.getExpression1(), tables);
      }
      else if(root != null) {
         for(int i = 0; i < root.getChildCount(); i++) {
            XNode child = root.getChild(i);

            if(child instanceof XFilterNode) {
               getTables0((XFilterNode) child, tables);
            }
         }
      }
   }

   /**
    * Get columns info of specifed table.
    * @param path table path
    * @param query query object
    * @return XTypeNode list
    */
   public static XTypeNode[] getTableColumns(String path, XQuery query,
                                             Object session) {
      XDataSource ds = query == null ? null : query.getDataSource();
      XTypeNode[] result = getTableColumns(path, ds, session);

      if(result.length != 0) {
         return result;
      }

      if(query.getPartition() != null) {
         XDataModel model =
            DataSourceRegistry.getRegistry().getDataModel(ds.getFullName());
         XPartition partition = model.getPartition(query.getPartition());
         PartitionTable view = partition.getPartitionTable(path);

         if(view != null) {
            return view.getColumns();
         }
      }

      return new XTypeNode[0];
   }

   /**
    * Get columns info of specifed table.
    * @param path - table path
    * @return XTypeNode list
    */
   public static XTypeNode[] getTableColumns(String path, XDataSource xds,
                                             Object session)
   {
      ArrayList<XTypeNode> list = new ArrayList<>();
      String table, schema, catalog;
      table = schema = catalog = null;
      String[] array = Tool.splitWithQuote(path, ".", '\\');
      boolean supportCatalog = false;

      try {
         table = array[array.length - 1];
         schema = array[array.length - 2];
         catalog = array[array.length - 3];
         supportCatalog = true;
      }
      catch(Exception ex) {
         // ignore it
      }

      if(table != null && table.length() > 0) {
         try {
            XRepository repository = XRepository.getRepository();
            XNode mtype = new XNode(table);

            // get cols for schema.catalog.table or catalog.table
            mtype.setAttribute("schema", schema);
            mtype.setAttribute("catalog", catalog);
            mtype.setAttribute("supportCatalog", supportCatalog + "");
            XNode cols = repository.getMetaData(session, xds, mtype, true,null);
            cols = cols.getChild("Result");

            // failed? try getting cols for catalog.schema.table or schema.table
            if(cols == null || cols.getChildCount() == 0) {
               mtype.setAttribute("schema", catalog);
               mtype.setAttribute("catalog", schema);
               mtype.setAttribute("supportCatalog", supportCatalog + "");
               cols = repository.getMetaData(session, xds, mtype, true, null);
               cols = cols.getChild("Result");
            }

            if(cols != null) {
               for(int i = 0; i < cols.getChildCount(); i++) {
                  list.add((XTypeNode) cols.getChild(i));
               }
            }
         }
         catch(Exception e) {
            LOG.error("Failed to get meta-data for table: " + table, e);
         }
      }

      return (XTypeNode[]) list.toArray(new XTypeNode[list.size()]);
   }

   /**
    * Get all tables which have link to this query's tables.
    * @return table aliases and the real physical table.
    */
   public static Map<?, ?> getAllRelatedTables(JDBCQuery query) {
      Map<Object, Object> map = new HashMap<>();
      SQLDefinition sql = query.getSQLDefinition();

      if(sql instanceof UniformSQL) {
         UniformSQL usql = (UniformSQL) sql;

         if(usql.getParseResult() == UniformSQL.PARSE_SUCCESS) {
            try {
               XDataModel model = XRepository.getRepository().getDataModel(
                  query.getDataSource().getFullName());

               if(model != null) {
                  String[] tbls = new String[usql.getTableCount()];

                  for(int i = 0; i < usql.getTableCount(); i++) {
                    tbls[i] =
                       usql.getTableName(usql.getTableAlias(i)).toString();
                  }

                  XPartition partition =
                     model.getPartition(query.getPartition());

                  if(partition != null) {
                     partition = partition.applyAutoAliases();

                     for(int i = 0; i < tbls.length; i++) {
                        JDBCModelHandler.findRelatedTables(tbls[i], map,
                                                           partition);
                     }
                  }
               }
            }
            catch(Exception ex) {
               LOG.error("Failed to get related tables in partition", ex);
            }
         }
      }

      return map;
   }

   /**
    * Find a partition in the model that contains all tables in the list.
    * The partition is a runtime partition which already applied auto alias.
    */
   public static XPartition findPartitionContaining(XDataModel model, String[] tbls) {
      XPartition partition = null;

      // find a partition that contains all tables in the query
      for(String pname : model.getPartitionNames()) {
         XPartition part = model.getPartition(pname);
         boolean notfound = false;

         for(int i = 0; i < tbls.length; i++) {
            if(!part.containsTable(tbls[i])) {
               notfound = true;
               break;
            }
         }

         if(!notfound) {
            partition = part;
            break;
         }
      }

      if(partition != null) {
         partition = partition.applyAutoAliases();
      }

      return partition;
   }

   /**
    * Check if a column is an aggregate expression.
    */
   public static boolean isAggregateExpression(String exp) {
      exp = exp.toLowerCase().trim();

      for(int i = 0; i < aggregateFunction.length; i++) {
         int idx = exp.indexOf(aggregateFunction[i]);

         if(idx >= 0 && exp.length() > (idx  + aggregateFunction[i].length()) &&
            exp.charAt(idx + aggregateFunction[i].length()) == '(' &&
            exp.charAt(exp.length() -1) == ')') {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if table is used in the expression.
    */
   private static void getTable(XExpression expr, Set<String> tables) {
      Object val = expr.getValue();

      if(expr.getType().equals(XExpression.FIELD) && val instanceof String) {
         String str = val.toString();
         int dot = str.lastIndexOf('.');

         if(dot > 0) {
            tables.add(str.substring(0, dot));
         }
      }
   }

   /**
    * Check if this exception is a user cancel exception.
    */
   public static boolean isCancelled(Exception ex, Statement stmt) {
      boolean cancelled = false;

      if(ex != null) {
         String msg = ex.getMessage();

         if(msg != null) {
            cancelled = msg.indexOf("ORA-01013:") >= 0 ||
               msg.indexOf("ORA-01009:") >= 0 ||
               msg.indexOf("ORA-01002:") >= 0;
         }
      }

      if(stmt != null && !cancelled) {
         cancelled = QueryManager.isCancelled(stmt);
      }

      return cancelled;
   }

   static class Pair {
      public Pair(Object o1, Object o2) {
         this.o1 = o1;
         this.o2 = o2;
      }

      @Override
      public boolean equals(Object o) {
         if(o instanceof Pair) {
            Pair po = (Pair) o;
            return Tool.equals(o1, po.o1) &&
               Tool.equals(o2, po.o2);
         }

         return false;
      }

      @Override
      public int hashCode() {
         return (o1 == null ? 0 : o1.hashCode()) +
            (o2 == null ? 0 : o2.hashCode());
      }

      Object o1;
      Object o2;
   }

   /**
    * Get the sql server version.
    */
   public static String getSQLServerVersion(JDBCDataSource dx) {
      if(dx == null) {
         return null;
      }

      String url = dx.getURL();

      if(url.indexOf("jdbc:microsoft:sqlserver") >= 0) {
         return JDBCDataSource.SQLSERVER + "2000";
      }
      else if(url.indexOf("jdbc:sqlserver") >= 0) {
         return JDBCDataSource.SQLSERVER + "2005";
      }
      else {
         return null;
      }
   }

   /**
    * Get JDBC database type.
    * @param type type
    * @return DatabaseType. <tt>null</tt> if not fount.
    */
   public static DatabaseType getJDBCDatabaseType(String type) {
      return databaseTypes.stream()
         .filter(dbType -> dbType.getType().equals(type))
         .findFirst().orElse(null);
   }

   /**
    * Finds the database type that supports the specific driver class.
    * @param driverClass the fully-qualified class name of the JDBC driver.
    * @return the matching database type.
    */
   public static DatabaseType<?> getDatabaseTypeForDriver(String driverClass) {
      return databaseTypes.stream()
         .filter(dbType -> dbType.supportsDriverClass(driverClass) &&
            !CustomDatabaseType.TYPE.equals(dbType.getType())
         )
         .findFirst().orElse(getJDBCDatabaseType(CustomDatabaseType.TYPE));
   }

   /**
    * Build Database Definition.
    * @return DatabaseDefinition
    */
   public static DatabaseDefinition buildDatabaseDefinition(JDBCDataSource dataSource) {
      String driver = dataSource.getDriver();
      DatabaseType type;

      if(dataSource.isCustom()) {
         type = getJDBCDatabaseType(CustomDatabaseType.TYPE);
      }
      else {
         type = getDatabaseTypeForDriver(driver);
      }

      return buildDatabaseDefinition(dataSource, type);
   }

   /**
    * Build Database Definition.
    * @param jdbcDataSource JDBCDataSource
    * @param type jdbc driver type.
    * @return DatabaseDefinition
    */
   public static DatabaseDefinition buildDatabaseDefinition(JDBCDataSource jdbcDataSource,
                                                            DatabaseType type)
   {
      DatabaseDefinition result = new DatabaseDefinition();

      String url = jdbcDataSource.getURL();
      String driver = jdbcDataSource.getDriver();

      result.setName(jdbcDataSource.getName());
      result.setOldName(jdbcDataSource.getName());
      result.setType(type.getType());
      result.setDescription(jdbcDataSource.getDescription());

      result.setAuthentication(new AuthenticationDetails());
      result.getAuthentication().setRequired(jdbcDataSource.isRequireLogin());

      if(jdbcDataSource.isRequireLogin()) {
         result.getAuthentication().setUseCredentialId(jdbcDataSource.isUseCredentialId());

         if(!jdbcDataSource.isUseCredentialId()) {
            result.getAuthentication().setUserName(jdbcDataSource.getUser());
            result.getAuthentication().setPassword(
               Tool.isEmptyString(jdbcDataSource.getPassword()) ? "" : Util.PLACEHOLDER_PASSWORD);
         }
         else {
            result.getAuthentication().setCredentialId(jdbcDataSource.getCredentialId());
         }
      }

      result.setInfo(type.createDatabaseInfo());
      result.getInfo().setProductName(jdbcDataSource.getProductName());
      result.getInfo().setPoolProperties(jdbcDataSource.getPoolProperties());

      result.setNetwork(type.parse(driver, url, result.getInfo()));
      result.setDeletable(true);
      result.setUnasgn(jdbcDataSource.isUnasgn());
      result.getInfo().setCustomEditMode(jdbcDataSource.isCustomEditMode() || type instanceof CustomDatabaseType);
      result.getInfo().setCustomUrl(jdbcDataSource.getCustomUrl() == null ? url : jdbcDataSource.getCustomUrl());
      result.setAnsiJoin(jdbcDataSource.isAnsiJoin());
      result.setReadOnly(jdbcDataSource.isReadOnly());
      result.setDefaultDatabase(jdbcDataSource.getDefaultDatabase());
      result.setTableNameOption(jdbcDataSource.getTableNameOption());
      result.setTransactionIsolation(jdbcDataSource.getTransactionIsolation());
      result.setChangeDefaultDB(!Tool.isEmptyString(jdbcDataSource.getDefaultDatabase()));

      // the test query field of a custom database edits the connectionTestQuery pool
      // property, so it is not listed in the pool properties table too. The Access editor has
      // no test query field and keeps the property in the table.
      if(type.getType().equals(CustomDatabaseType.TYPE)) {
         TreeMap<String, String> poolProperties = jdbcDataSource.getPoolProperties() == null ?
            null : new TreeMap<>(jdbcDataSource.getPoolProperties());
         String testQuery = poolProperties == null ?
            null : poolProperties.remove(CONNECTION_TEST_QUERY_PROPERTY);

         // a test query saved in SreeEnv by an older version is shown, so the user sees it
         // and moves it to the pool properties when saving the data source
         if(testQuery == null) {
            testQuery = getConnectionTestQuery(jdbcDataSource.getFullName());
         }

         CustomDatabaseType.CustomDatabaseInfo customInfo =
            (CustomDatabaseType.CustomDatabaseInfo) result.getInfo();
         customInfo.setPoolProperties(poolProperties);
         customInfo.setTestQuery(testQuery);
      }

      return result;
   }

   /**
    * Check full outer join support
    * @param xds JDBCDataSource
    * @param portalData true if called for portal data model, else not.
    */
   public static boolean supportFullOuterJoin(JDBCDataSource xds, boolean portalData) {
      if(xds != null) {
         SQLHelper helper = null;

         if(portalData) {
            // portal data model don't need match datasource for user.
            helper = SQLHelper.getSQLHelper(xds, null, null);
         }
         else {
            helper = SQLHelper.getSQLHelper(xds);
         }

         if(helper != null) {
            return helper.supportsOperation(SQLHelper.FULL_OUTERJOIN);
         }
      }

      return false;
   }

   /**
    * Format url by databaseDefinition
    * @param databaseDefinition DatabaseDefinition
    * @return url string. <tt>null</tt> if DatabaseType is Not Found.
    */
   public static String formatUrl(DatabaseDefinition databaseDefinition) {
      assert databaseDefinition != null;
      DatabaseType jdbcDatabaseType = getJDBCDatabaseType(databaseDefinition.getType());

      if(jdbcDatabaseType == null) {
         LOG.warn("JDBC Database Type {} is Not Found! ", databaseDefinition.getType());

         return null;
      }

      return jdbcDatabaseType.formatUrl(databaseDefinition.getNetwork(), databaseDefinition.getInfo());
   }

   /**
    * Creates the query for a table.
    *
    * @param dataSource the data source.
    * @param tablesMap  the selected table name -> entry map.
    * @param columns    the selected column names.
    * @param joins      the table join definitions.
    * @param conditions the query condition list.
    * @return the SQL definition.
    */
   public static UniformSQL createSQL(JDBCDataSource dataSource,  Map<String, AssetEntry> tablesMap,
                                      String[] columns, XJoin[] joins, List<DataConditionItem> conditions,
                                      Principal principal)
      throws Exception
   {
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(dataSource);
      sql.setSqlQuery(true);
      String[] tables = JDBCUtil.getTableNames(tablesMap);

      for(String table : tables) {
         SelectTable selectTable = sql.addTable(table);
         AssetEntry tableEntry = tablesMap.get(table);

         if(tableEntry != null) {
            selectTable.setCatalog(tableEntry.getProperty(XSourceInfo.CATALOG));
            selectTable.setSchema(tableEntry.getProperty(XSourceInfo.SCHEMA));
         }
      }

      String quote = XUtil.getQuote(dataSource);
      JDBCSelection selection = new JDBCSelection();
      Set<String> aliases = new HashSet<>();

      for(String path : columns) {
         String table = null;
         String column;
         String alias;

         int index = -1;
         boolean quoted = path.endsWith(quote);

         if(quoted) {
            index = path.lastIndexOf(quote, path.length() - 1 - quote.length());
            index = path.lastIndexOf('.', index);
         }
         else {
            index = path.lastIndexOf('.');
         }

         int counter = 1;

         if(index < 0) {
            alias = column = path;
         }
         else {
            alias = column = path.substring(index + 1);

            if(quoted) {
               alias = column = alias.substring(1, alias.length() - 1);
            }

            table = path.substring(0, index);
         }

         while(aliases.contains(alias)) {
            ++counter;
            alias = column + counter;
         }

         String type = XField.STRING_TYPE;
         AssetEntry columnEntry =
            JDBCUtil.getTargetEntryByName(tablesMap.get(table), path, dataSource, principal);
         type = columnEntry != null && columnEntry.getProperty("dtype") != null ?
            columnEntry.getProperty("dtype") : type;

         aliases.add(alias);
         index = selection.addColumn(path);
         selection.setTable(path, table);
         // store the name itself, a name the database can't take is replaced by an ALIAS_n
         // each time the sql is generated and mapped back in the result (Bug #77711)
         selection.setAlias(index, alias);
         selection.setType(path, type);
      }

      sql.setSelection(selection);

      for(XJoin join : joins) {
         sql.addJoin(join);
      }

      VariableTable vtable = new VariableTable(false);
      XFilterNode conditionNode = JDBCUtil.createConditionXFilterNode(conditions);
      XFilterNode root = sql.getWhere();

      if(root == null) {
         sql.setWhere(conditionNode);
      }
      else {
         XSet newroot = new XSet(XSet.AND);
         newroot.addChild(root);
         newroot.addChild(conditionNode);
         sql.setWhere(newroot);
      }

      sql.applyVariableTable(vtable);
      sql.clearSQLString();
      sql.clearCachedString();

      return sql;
   }

   /**
    * Gets the names of the selected tables.
    *
    * @return the table names.
    */
   public static String[] getTableNames(Map<String, AssetEntry> tablesMap) {
      ArrayList<AssetEntry> tables = new ArrayList<>(tablesMap.values());

      String[] result = new String[tables.size()];

      for(int i = 0; i < tables.size(); i++) {
         result[i] = tables.get(i).getProperty("source");
      }

      return result;
   }

   public static AssetEntry getTargetEntryByName(AssetEntry parentEntry, String columnPath,
                                                 JDBCDataSource dataSource, Principal principal)
   {
      if(parentEntry == null) {
         return null;
      }

      AssetRepository assetRepository = ViewsheetEngine.getViewsheetEngine().getAssetRepository();
      AssetEntry.Selector selector =
         new AssetEntry.Selector(AssetEntry.Type.DATA, AssetEntry.Type.PHYSICAL);

      try {
         AssetEntry[] entries = assetRepository.getEntries(
            parentEntry, principal, ResourceAction.READ, selector);
         SQLHelper sqlHelper = SQLHelper.getSQLHelper(dataSource);
         String noQuoteColPath = trimColumnPathQuote(columnPath, sqlHelper);

         for(AssetEntry entry : entries) {
            String path = entry.getProperty("source") + "." + entry.getProperty("attribute");
            String qualifiedPath =
               entry.getProperty("source") + "." + entry.getProperty("qualifiedAttribute");

            if(Tool.equals(path, columnPath)) {
               return entry;
            }

            if(Tool.equals(noQuoteColPath, trimColumnPathQuote(path, sqlHelper)) ||
               Tool.equals(noQuoteColPath, trimColumnPathQuote(qualifiedPath, sqlHelper)))
            {
               return entry;
            }
         }
      }
      catch(Exception e) {
         // ignore
      }

      return null;
   }

   private static String trimColumnPathQuote(String columnPath, SQLHelper sqlHelper) {
      if(sqlHelper == null) {
         return columnPath;
      }

      String quote = sqlHelper.getQuote();
      String[] arr = Tool.splitWithQuote(columnPath, ".", quote.charAt(0));
      StringBuilder stringBuilder = new StringBuilder();

      for(int i = 0; i < arr.length; i++) {
         stringBuilder.append(arr[i]);

         if(i != arr.length - 1) {
            stringBuilder.append('.');
         }
      }

      return stringBuilder.toString();
   }

   public static XFilterNode createXFilterNode(Clause c) throws Exception {
      XFilterNode xcondition = XFilterNode.createConditionNode(c.getOperation().getSymbol());

      if(xcondition instanceof XUnaryCondition) {
         ClauseValue value1 = c.getValue1();
         String expression1x = value1.getExpression();
         String type1x = checkType(value1.getType());
         XExpression xex = createXExpression(type1x, expression1x, value1.getQuery());
         xex.toString();
         ((XUnaryCondition) xcondition).setExpression1(xex);
      }
      else if(xcondition instanceof XBinaryCondition) {
         ClauseValue value1 = c.getValue1();
         String expression1x = value1.getExpression();
         String type1x = checkType(value1.getType());
         XExpression xe1x = createXExpression(type1x, expression1x, value1.getQuery());
         ((XBinaryCondition) xcondition).setExpression1(xe1x);

         ClauseValue value2 = c.getValue2();
         String expression2x = value2.getExpression();
         String type2x = checkType(value2.getType());
         XExpression xe2x = createXExpression(type2x, expression2x, value2.getQuery());
         ((XBinaryCondition) xcondition).setExpression2(xe2x);
      }
      else if(xcondition instanceof XTrinaryCondition) {
         ClauseValue value1 = c.getValue1();
         String expression1x = value1.getExpression();
         String type1x = checkType(value1.getType());
         XExpression xe1x = createXExpression(type1x, expression1x, value1.getQuery());
         ((XTrinaryCondition) xcondition).setExpression1(xe1x);

         ClauseValue value2 = c.getValue2();
         String expression2x = value2.getExpression();
         String type2x = checkType(value2.getType());
         XExpression xe2x = createXExpression(type2x, expression2x, value2.getQuery());
         ((XTrinaryCondition) xcondition).setExpression2(xe2x);

         ClauseValue value3 = c.getValue3();
         String expression3x = value3.getExpression();
         String type3x = checkType(value3.getType());
         XExpression xe3x = createXExpression(type3x, expression3x, value3.getQuery());
         ((XTrinaryCondition) xcondition).setExpression3(xe3x);
      }

      xcondition.setIsNot(c.isNegated());

      return xcondition;
   }

   public static Clause createCondition(XFilterNode xfn, XDataSource datasource) {
      Clause c = new Clause();

      if(xfn instanceof XUnaryCondition) {
         c.setValue1(getClauseValue(xfn.getExpression1(), datasource));
         Operation op = new Operation();
         String symbol = getClauseOpSymbol(xfn, ((XUnaryCondition) xfn).getOp());
         op.setName(XFilterNode.getOpName(symbol));
         op.setSymbol(symbol);
         c.setOperation(op);
         c.setValue2(new ClauseValue(XExpression.VALUE));
         c.setValue3(new ClauseValue(XExpression.VALUE));
      }
      else if(xfn instanceof XBinaryCondition) {
         c.setValue1(getClauseValue(xfn.getExpression1(), datasource));
         c.setValue2(getClauseValue(((XBinaryCondition) xfn).getExpression2(), datasource));

         Operation op = new Operation();
         String symbol = getClauseOpSymbol(xfn, ((XBinaryCondition) xfn).getOp());
         op.setName(XFilterNode.getOpName(symbol));
         op.setSymbol(symbol);
         c.setOperation(op);
         c.setValue3(new ClauseValue(XExpression.VALUE));
      }
      else if(xfn instanceof XTrinaryCondition) {
         c.setValue1(getClauseValue(xfn.getExpression1(), datasource));
         c.setValue2(getClauseValue(((XTrinaryCondition) xfn).getExpression2(), datasource));
         c.setValue3(getClauseValue(((XTrinaryCondition) xfn).getExpression3(), datasource));

         Operation op = new Operation();
         String symbol = getClauseOpSymbol(xfn, ((XTrinaryCondition) xfn).getOp());
         op.setName(XFilterNode.getOpName(symbol));
         op.setSymbol(symbol);
         c.setOperation(op);
      }

      c.setNegated(xfn.isIsNot());
      c.setValue(xfn.toString());

      return c;
   }

   /**
    * Get the operator symbol sent to the conditions pane. The parser keeps an operator as
    * typed (e.g. "is null", "Like"), so send the canonical symbol the pane's operator list
    * uses. "!=" is sent as "<>" for a plain condition (not a join). An operator in no
    * operator list is kept as is.
    */
   private static String getClauseOpSymbol(XFilterNode xfn, String op) {
      if("!=".equals(op) && xfn instanceof XBinaryCondition && !(xfn instanceof XJoin)) {
         return "<>";
      }

      String symbol = XFilterNode.getCanonicalOpSymbol(op);
      return symbol == null || symbol.isEmpty() ? op : symbol;
   }

   private static ClauseValue getClauseValue(XExpression xe, XDataSource dataSource) {
      String value = convertExpressionToString(xe.getValue());
      String type =  correctType(value, xe.getType());
      ClauseValue clauseValue = new ClauseValue(type);

      if(XExpression.SUBQUERY.equals(xe.getType())) {
         SQLQueryDialogModel model = new SQLQueryDialogModel();
         model.setDataSource(dataSource.getFullName());
         model.getDataSources().add(dataSource.getFullName());
         BasicSQLQueryModel simpleQueryModel = new BasicSQLQueryModel();
         simpleQueryModel.setSqlParseResult(Catalog.getCatalog().getString("designer.qb.parseInit"));

         boolean supportOuterFullJoin = true;
         SQLHelper helper = SQLHelper.getSQLHelper(dataSource);

         if(!helper.supportsOperation(SQLHelper.FULL_OUTERJOIN)) {
            supportOuterFullJoin = false;
         }

         model.getSupportsFullOuterJoin().add(supportOuterFullJoin);
         Object expressionValue = xe.getValue();

         if(expressionValue instanceof UniformSQL) {
            UniformSQL sql = (UniformSQL) expressionValue;
            simpleQueryModel.setSqlString(sql.getSQLString());
            simpleQueryModel.setSqlEdited(true);
            model.setFreeFormSqlEnabled(true);
            simpleQueryModel.setSqlParseResult(getParseResult(sql.getParseResult()));
         }

         model.setSimpleModel(simpleQueryModel);
         clauseValue.setQuery(model);
      }
      else {
         clauseValue.setExpression(value);
      }

      return clauseValue;
   }

   public static String getParseResult(int parseResult) {
      switch(parseResult) {
         case UniformSQL.PARSE_SUCCESS:
            return Catalog.getCatalog().getString("designer.qb.parseSuccess");
         case UniformSQL.PARSE_PARTIALLY:
            return Catalog.getCatalog().getString("designer.qb.parsePartially");
         case UniformSQL.PARSE_FAILED:
            return Catalog.getCatalog().getString("designer.qb.parseFailed");
         default:
            return Catalog.getCatalog().getString("designer.qb.parseInit");
      }
   }

   public static void fixTableLocation(UniformSQL sql) {
      if(sql != null) {
         for(int i = 0; i < sql.getTableCount(); i++) {
            Point location = sql.getTableLocation(i);

            if(location.x < 0 || location.y < 0) {
               initSelectTableLocation(sql);
               break;
            }
         }
      }
   }

   public static void initSelectTableLocation(UniformSQL sql) {
      if(sql != null) {
         int defaultPadding = QueryGraphModelService.DEFAULT_GRAPH_VIEW_PADDING;
         int graphNodeHeight = QueryGraphModelService.GRAPH_NODE_HEIGHT;
         int addNodeTopGap = QueryGraphModelService.ADD_NODE_TOP_GAP;

         for(int i = 0; i < sql.getTableCount(); i++) {
            SelectTable selectTable = sql.getSelectTable(i);
            selectTable.setLocation(
               new Point(defaultPadding, defaultPadding + (graphNodeHeight + addNodeTopGap) * i));
         }
      }
   }

   public static String getTablePath(JDBCDataSource dataSource, XNode tableNode) {
      StringBuilder path =
         new StringBuilder().append(dataSource.getFullName()).append('/');
      path.append(tableNode.getAttribute("type")).append('/');

      if(tableNode.getAttribute("catalog") != null) {
         path.append(tableNode.getAttribute("catalog")).append('/');
      }

      if(tableNode.getAttribute("schema") != null) {
         path.append(tableNode.getAttribute("schema")).append('/');
      }

      path.append(tableNode.getName());
      return path.toString();
   }

   public static String getTablePath(String datasource, Object type, Object catalog, Object schema,
                                     String tableName)
   {
      StringBuilder path =
         new StringBuilder().append(datasource).append('/');
      path.append(type).append('/');

      if(catalog != null) {
         path.append(catalog).append('/');
      }

      if(schema != null) {
         path.append(schema).append('/');
      }

      path.append(tableName);
      return path.toString();
   }

   public static XFilterNode createConditionXFilterNode(List<DataConditionItem> conditions)
      throws Exception
   {
      HierarchyList hl = new FilterList();
      HierarchyListModel clm = new HierarchyListModel(hl);

      for(DataConditionItem ci : conditions) {
         if(ci instanceof Clause) {
            XFilterNode xfn = JDBCUtil.createXFilterNode((Clause) ci);
            XFilterNodeItem xfni = new XFilterNodeItem(xfn, ci.getLevel());
            clm.append(xfni);
         }
         else if(ci instanceof Conjunction) {
            XSet xs = new XSet(((Conjunction) ci).getConjunction());
            xs.setIsNot(((Conjunction) ci).isIsNot());
            XSetItem xsi = new XSetItem(xs, ci.getLevel());
            clm.append(xsi);
         }
      }

      clm.fixConditions();
      ConditionListHandler handler = new ConditionListHandler();
      return handler.createXFilterNode(clm.getHierarchyList());
   }

   public static List<String> getAllTableAliases(JDBCQuery xquery) {
      List<String> aliases = new ArrayList<>();
      UniformSQL sqlDefinition = (UniformSQL) xquery.getSQLDefinition();

      for(int i = 0; i < sqlDefinition.getTableCount(); i++) {
         aliases.add(sqlDefinition.getTableAlias(i));
      }

      return aliases;
   }

   public static String replaceTableInExpression(Vector<SelectTable> tables, String expression,
                                                 Hashtable<String, String> aliasMap, JDBCDataSource dataSource)
   {
      if(Tool.isEmptyString(expression) || aliasMap == null ||
         aliasMap.size() == 0 || dataSource == null)
      {
         return expression;
      }

      SQLHelper helper = SQLHelper.getSQLHelper(dataSource);
      Set<String> keys = aliasMap.keySet();
      Map<String, String> qualifiers = new HashMap<>();

      for(String key : keys) {
         String newAlias = aliasMap.get(key);
         String tableName = getTableName(tables, newAlias);
         String oldAlias = getQuoteAlias(key, helper, tableName);
         String nalias = getQuoteAlias(newAlias, helper, tableName);

         if(!oldAlias.equals(nalias)) {
            qualifiers.put(oldAlias, nalias);
         }
      }

      // a literal match at the start of an identifier, so max(a.x) and "a".x are not
      // touched by a.x (#77569)
      return qualifiers.isEmpty() ? expression :
         SQLHelper.replaceQualifiers(expression, qualifiers);
   }

   private static String getTableName(Vector<SelectTable> tables, String alias) {
      for(SelectTable table : tables) {
         if(Tool.equals(table.getAlias(), alias)) {
            return (String) table.getName();
         }
      }

      return null;
   }

   public static String getRealTableName(SelectTable table) {
      return getRealTableName(Tool.toString(table.getName()), table.getCatalog(), table.getSchema());
   }

   public static String getRealTableName(String tableFullName, String catalog, String schema) {
      if(!tableFullName.contains(".")) {
         return tableFullName;
      }

      if(catalog != null) {
         tableFullName = tableFullName.startsWith(catalog) ?
            tableFullName.substring(catalog.length() + 1) : tableFullName;
      }

      if(schema != null) {
         tableFullName = tableFullName.startsWith(schema) ?
            tableFullName.substring(schema.length() + 1) : tableFullName;
      }

      return tableFullName;
   }

   private static String getQuoteAlias(String alias, SQLHelper helper, String tableName) {
      if(!Tool.equals(alias, tableName)) {
         alias = XUtil.quoteAlias(alias, helper);
      }
      else {
         alias = helper.quoteTableName(alias);
      }

      return alias;
   }

   /**
    * Convert the expression value to string.
    * @param value expression value.
    * @return
    */
   private static String convertExpressionToString(Object value) {
      if(value instanceof UniformSQL) {
         return ((UniformSQL) value).getSQLString();
      }
      else if(value instanceof String[]) {
         return String.join(",", ((String[]) value));
      }

      return (String) value;
   }

   /**
    * Since the Session Data and Variable types get stored as Expression types, this method replaces Expression type with appropriate type.
    *
    * @param value the value of the expression.
    * @param type  the type of the expression.
    *
    * @return real type name.
    */
   private static String correctType(Object value, String type) {
      if(value instanceof String) {
         String strValue = (String) value;
         boolean isSession = type.equals(XExpression.EXPRESSION) && ("$(_USER_)".equals(strValue) ||
            "$(_GROUPS_)".equals(value) ||  "$(_ROLES_)".equals(strValue));
         boolean isVariable = type.equals(XExpression.EXPRESSION) && strValue.length() >= 3 &&
            strValue.startsWith("$(");

         if(isSession) {
            return "Session Data";
         }
         else if(isVariable) {
            return XExpression.VARIABLE;
         }
         else {
            return type;
         }
      }

      return type;
   }

   /**
    * Converts Session Data and Variable types to Expression types.
    *
    * @param type  the type of the expression.
    *
    * @return real type name.
    */
   private static String checkType(String type) {
      if("Session Data".equals(type) || type.equals(XExpression.VARIABLE)) {
         return XExpression.EXPRESSION;
      }
      else {
         return type;
      }
   }

   private static XExpression createXExpression(String type, String expression,
                                                SQLQueryDialogModel model)
      throws Exception
   {
      Object value = expression;

      if(XExpression.SUBQUERY.equals(type)) {
         BasicSQLQueryModel queryModel = model.getSimpleModel();

         if(queryModel.getSqlEdited()) {
            String sqlString = queryModel.getSqlString();
            String dataSource = model.getDataSource();
            XDataSource xds = XRepository.getRepository().getDataSource(dataSource);
            UniformSQL sql = new UniformSQL();
            sql.setDataSource((JDBCDataSource) xds);

            synchronized(sql) {
               sql.setParseSQL(true);
               sql.setSQLString(sqlString, true);
               sql.wait();
            }

            value = sql;
         }
         else {
            value = JDBCUtil.createSQL(
               (JDBCDataSource) XRepository.getRepository().getDataSource(model.getDataSource()),
               queryModel.getTables(), queryModel.getSelectedColumns(),
               queryModel.toXJoins(), queryModel.getConditionList(),
               ThreadContext.getContextPrincipal());
         }
      }

      return new XExpression(value, type);
   }

   public static String quoteMapKeyAccessForParsing(String sqlString) {
      if(Tool.isEmptyString(sqlString)) {
         return sqlString;
      }

      Pattern pattern = Pattern.compile(MAP_KEY_ACCESS_PATTERN);
      Matcher matcher = pattern.matcher(sqlString);

      if(!matcher.find()) {
         return sqlString;
      }

      StringBuilder result = new StringBuilder();
      matcher.reset();

      while(matcher.find()) {
         String matchedWhole = matcher.group();
         matchedWhole = Tool.buildString("\"", matchedWhole, "\"");
         matcher.appendReplacement(result, Matcher.quoteReplacement(matchedWhole));
      }

      matcher.appendTail(result);

      return result.toString();
   }

   /**
    * Gets the connection test query that an older version saved in SreeEnv. The connection pool
    * does not read it; the test query is kept in the
    * {@link #CONNECTION_TEST_QUERY_PROPERTY} pool property of the data source. The data source
    * editor shows this value only when the pool property is not set. The value is stored in
    * the current organization's scope, because data source names are only unique within an
    * organization. Values saved before the key was organization scoped are global and are
    * attributed to the host organization only.
    *
    * @param fullName the data source full name.
    *
    * @return the test query or <code>null</code> if none is set.
    */
   public static String getConnectionTestQuery(String fullName) {
      String key = getConnectionTestQueryKey(fullName);
      String orgID = getConnectionTestQueryOrgID();

      if(orgID == null || isHostOrganization(orgID)) {
         // the organization key first, then the legacy global key
         return SreeEnv.getProperty(key);
      }

      return SreeEnv.getProperty("inetsoft.org." + orgID + "." + key, false, false);
   }

   /**
    * Sets the legacy SreeEnv connection test query of a data source in the current
    * organization's scope. It is only used to move a legacy value to a renamed data source; the
    * data source editor saves the test query in the {@link #CONNECTION_TEST_QUERY_PROPERTY} pool
    * property.
    *
    * @param fullName  the data source full name.
    * @param testQuery the test query.
    */
   public static void setConnectionTestQuery(String fullName, String testQuery) {
      SreeEnv.setProperty(getConnectionTestQueryKey(fullName), testQuery, true);
   }

   /**
    * Removes the connection test query of a data source in the current organization's scope.
    * In the host organization the legacy global key is removed too, so that it is not shown
    * again after the user clears the test query or saves it to the pool properties.
    *
    * @param fullName the data source full name.
    */
   public static void removeConnectionTestQuery(String fullName) {
      String key = getConnectionTestQueryKey(fullName);
      String orgID = getConnectionTestQueryOrgID();
      SreeEnv.remove(key, true);

      if(orgID != null && isHostOrganization(orgID)) {
         SreeEnv.remove(key);
      }
   }

   /**
    * Moves the legacy SreeEnv connection test query of a renamed or moved data source to its new
    * name in the current organization's scope, so that the data source editor still shows it
    * until the data source is saved. If the old name has no test query, a value left at the new
    * name by a data source deleted earlier is removed, so that it is not shown for this one.
    *
    * @param oldName the old data source full name.
    * @param newName the new data source full name.
    *
    * @return <code>true</code> if a property was changed and SreeEnv needs to be saved.
    */
   public static boolean renameConnectionTestQuery(String oldName, String newName) {
      String testQuery = getConnectionTestQuery(oldName);
      boolean changed = removeConnectionTestQueryIfSet(newName);

      if(testQuery != null) {
         removeConnectionTestQuery(oldName);
         setConnectionTestQuery(newName, testQuery);
         changed = true;
      }

      return changed;
   }

   /**
    * Removes the connection test query of a data source in the current organization's scope
    * if one is set.
    *
    * @param fullName the data source full name.
    *
    * @return <code>true</code> if a property was removed and SreeEnv needs to be saved.
    */
   public static boolean removeConnectionTestQueryIfSet(String fullName) {
      if(getConnectionTestQuery(fullName) == null) {
         return false;
      }

      removeConnectionTestQuery(fullName);
      return true;
   }

   private static String getConnectionTestQueryKey(String fullName) {
      return "inetsoft.uql.jdbc.pool." + fullName + ".connectionTestQuery";
   }

   /**
    * Gets the organization that SreeEnv scopes the test query to, or <code>null</code> if
    * the thread has no principal and SreeEnv uses the global key.
    */
   private static String getConnectionTestQueryOrgID() {
      if(ThreadContext.getPrincipal() == null && ThreadContext.getContextPrincipal() == null) {
         return null;
      }

      return OrganizationManager.getInstance().getCurrentOrgID();
   }

   private static boolean isHostOrganization(String orgID) {
      // the enterprise organization manager does not lower case the organization ID
      return Organization.getDefaultOrganizationID().equalsIgnoreCase(orgID);
   }

   // table xnode->XTypeNode(columns)
   private static Hashtable<Pair, XTypeNode> tablemeta = new Hashtable<>();

   private static final String [] aggregateFunction =
      {"sum", "count", "avg", "min", "max"};

   /**
    * The pool property that holds the connection test query of a data source.
    */
   public static final String CONNECTION_TEST_QUERY_PROPERTY = "connectionTestQuery";

   private static final List<DatabaseType> databaseTypes;
   private static final String MAP_KEY_ACCESS_PATTERN = "([^\\s\\[\\]]+)\\[\\s*'([^\\s']+)'\\s*\\]";

   static {
      databaseTypes = new ArrayList<>();

      databaseTypes.add(new AccessDatabaseType());
      databaseTypes.add(new DB2DatabaseType());
      databaseTypes.add(new DB2V8DatabaseType());
      databaseTypes.add(new InformixDatabaseType());
      databaseTypes.add(new MySQLDatabaseType());
      databaseTypes.add(new OracleDatabaseType());
      databaseTypes.add(new PostgreSQLDatabaseType());
      databaseTypes.add(new SQLServerDatabaseType());
      databaseTypes.add(new CustomDatabaseType());
   }

   // the longest wait for the parse of reparseStoredWildcard. The parse queues on the single
   // parser thread (UniformSQL.parserPool) behind the other parses, and a parse itself may take
   // up to two PARSE_PERIODs (8s) with its fallbacks, so the wait allows a few queued parses.
   // When it runs out, the sql isn't parsed again, and the caller keeps or fails the stored sql
   private static final long REPARSE_TIMEOUT = 30000L;
   private static final Logger LOG = LoggerFactory.getLogger(JDBCUtil.class);
}
