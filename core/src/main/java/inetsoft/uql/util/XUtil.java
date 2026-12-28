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
package inetsoft.uql.util;

import inetsoft.uql.erm.vpm.VpmProcessor;
import inetsoft.report.Hyperlink;
import inetsoft.report.composition.execution.ReportWorksheetProcessor;
import inetsoft.report.internal.binding.*;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.*;
import inetsoft.uql.Condition;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.*;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.schema.*;
import inetsoft.uql.script.XTableArray;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.rgraph.TableNode;
import inetsoft.uql.util.sqlparser.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.*;
import inetsoft.util.MessageFormat;
import inetsoft.util.audit.*;
import inetsoft.util.script.*;

import java.awt.*;
import java.beans.*;
import java.io.*;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.*;
import java.rmi.RemoteException;
import java.security.Principal;
import java.sql.*;
import java.text.*;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.*;
import java.util.function.*;
import java.util.regex.*;
import javax.xml.XMLConstants;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import com.zaxxer.hikari.HikariConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Node;

/**
 * Utility methods for inetsoft.uql packages.
 *
 * @version 5.1, 9/20/2003
 * @author InetSoft Technology Corp
 */
public final class XUtil {
   /**
    * Thread local variable to contain query infomation. Set an array with two
    * string: the name of the asset in which the query was executed and the
    * unique id for the query;
    */
   public static final ThreadLocal<List<String>> QUERY_INFOS = new ThreadLocal<>();

   /**
    * Thread local variable containing the current viewsheet assembly associated
    * with this query.
    */
   public static final ThreadLocal<String> VS_ASSEMBLY = new ThreadLocal<>();

   /**
    * Query map stores query and query info pairs.
    */
   public static final Map<String, QueryInfo> queryMap = new ConcurrentHashMap<>();

   /**
    * Database user name prefix.
    */
   public static final String DB_USER_PREFIX = "_Db_User_";
   /**
    * Database password prefix.
    */
   public static final String DB_PASSWORD_PREFIX = "_Db_Password_";

   /**
    * Database name.
    */
   public static final String DB_NAME_PARAMETER_NAME = "^Db_Name^";

   /**
    * Expand SQL columns from " select * ".
    * <p>
    * The datasource is assumed to have been connected on this session,
    * if not, the code call this method should take the responsibility
    * to explicitly connect the datasource.
    */
   public static void expandSQLColumns(XRepository repository, XTypeNode root,
                                       XQuery xquery, XDataSource dx,
                                       Object session) throws Exception {
      // expand '*' in SQL select
      for(int k = 0; k < root.getChildCount(); k++) {
         String child = root.getChild(k).getName();
         boolean containsStar = child.endsWith(".*");
         boolean isStar = child.equals("*");

         if(containsStar || isStar) {
            // @by mikec
            // Removed the code to invoke connection parameter dialog.
            // for if we invoke a java based GUI for connection parameter,
            // when this method be called from sree package, the program
            // will hung up on server side waiting for connection.
            // Any code call this method must take the responsibility
            // to show up the connection parameters dialog in a properly
            // way.

            String[] tnames = new String[3];
            String tname = null;

            // contains star?
            if(containsStar) {
               tname = child.substring(0, child.length() - 2);
            }
            // is star?
            else {
               XAgent agent = XAgent.getAgent(xquery);
               Object[] tables = agent.getTables(xquery);

               if(tables.length > 0) {
                  tname = tables[0] == null ? null : tables[0].toString();
               }
            }

            if(tname == null) {
               LOG.warn("can not expand node: {}", xquery);
               continue;
            }

            for(int i = 0; i < 3; i++) {
               int idx = tname.lastIndexOf('.');

               if(idx < 1) {
                  tnames[i] = tname;
                  break;
               }
               else {
                  tnames[i] = tname.substring(idx + 1);
                  tname = tname.substring(0, idx);
               }
            }

            XNode mtype = new XNode(tnames[0]);
            mtype.setAttribute("schema", tnames[1]);
            mtype.setAttribute("catalog", tnames[2]);

            XNode cols = repository.getMetaData(session, dx, mtype, true, null);
            cols = cols.getChild("Result");

            if(cols != null) {
               root.removeChild(k);
               for(int c = 0; c < cols.getChildCount(); c++) {
                  root.insertChild(k++, cols.getChild(c));
               }

               k--;
            }
         }
      }
   }

   /**
    * Remove quote.
    */
   public static String removeQuote(String name) {
      if(name == null) {
         return name;
      }

      int length = name.length();
      int idx = name.indexOf('\"');

      if(idx < 0 || (idx > 0 && name.charAt(idx - 1) != '.')) {
         return name;
      }

      int idx2 = name.indexOf('\"', idx + 1);

      if(idx2 < 0 || (idx2 < length - 1 && name.charAt(idx2 + 1) != '.')) {
         return name;
      }

      name = name.substring(0, idx) + name.substring(idx + 1, idx2) +
         name.substring(idx2 + 1);

      return removeQuote(name);
   }

   /**
    * Get the catalog part in table.
    * @return the catalog part in table.
    */
   public static String getCatalog(String tname) {
      int index = tname == null ? -1 :
         Tool.indexOfWithQuote(tname, ".", (char) 0);

      if(index < 0) {
         return null;
      }

      // catalog.schema.table
      String catalog = tname.substring(0, index);
      tname = tname.substring(index + 1);
      index = Tool.indexOfWithQuote(tname, ".", (char) 0);

      return index < 0 ? null : catalog;
   }

   /**
    * Clear the comments in the sql statement of a query.
    * @param query the specified query to modify.
    * @return the new query after the process.
    */
   public static XQuery clearComments(XQuery query) {
      return clearComments(query, null);
   }

   /**
    * Clear the comments in the sql statement of a query that is executed. Bug #77788, a comment
    * line (first non-blank characters --) that starts inside a slash-star comment in some
    * database and ends or changes that comment (a star-slash after the --) is the text of that
    * comment to the database. Removing it would let the comment run on to a later star-slash
    * and hide the sql between them, such as a vpm condition or the where clause, and keeping
    * it would run sql the vpm didn't read, so the query fails instead.
    * See SQLQuoteScanner.findCommentChanges.
    * @param query the specified query to modify.
    * @return the new query after the process.
    * @throws SQLException if a comment line ends or changes a slash-star comment.
    */
   public static XQuery clearCommentsToExecute(XQuery query) throws SQLException {
      List<String> closing = new ArrayList<>();
      XQuery result = clearComments(query, closing);

      if(!closing.isEmpty()) {
         throw new SQLException("The query " + query.getName() + " can't be run: its -- " +
            "comment line \"" + closing.get(0).trim() + "\" ends a /* */ comment, which the " +
            "databases read differently. Move the */ off the -- line.");
      }

      return result;
   }

   /**
    * Clear the comments in the sql statement of a query.
    * @param closing if not null, it gets the comment lines that end or change a slash-star
    *                comment.
    */
   private static XQuery clearComments(XQuery query, List<String> closing) {
      if(!(query instanceof JDBCQuery)) {
         return query;
      }

      query = (XQuery) query.clone();
      SQLDefinition definition = ((JDBCQuery) query).getSQLDefinition();

      if(!(definition instanceof UniformSQL)) {
         return query;
      }

      UniformSQL sql = (UniformSQL) definition;

      if(XUtil.isParsedSQL(sql)) {
         return query;
      }

      String str = sql.getSQLString();

      final StringBuilder sb = new StringBuilder();
      final List<String> lines = new ArrayList<>();
      final List<int[]> ranges = new ArrayList<>();
      SQLIterator iterator = new SQLIterator(str);
      SQLIterator.SQLListener listener = (type, value, comment) -> {
         switch(type) {
         case SQLIterator.TEXT_ELEMENT:
            sb.append(value);
            break;
         case SQLIterator.COLUMN_ELEMENT:
            sb.append(value);
            break;
         case SQLIterator.WHERE_ELEMENT:
            sb.append(value);
            break;
         case SQLIterator.COMMENT_ELEMENT:
            if(closing != null) {
               lines.add(value);
               ranges.add(new int[] { iterator.getLineStart(), iterator.getLineEnd() });
            }

            break;
         default:
            // do nothing
            break;
         }
      };

      iterator.addSQLListener(listener);
      iterator.iterate();

      if(closing != null) {
         boolean[] changed = SQLQuoteScanner.findCommentChanges(
            str, ranges.stream().mapToInt(range -> range[0]).toArray(),
            ranges.stream().mapToInt(range -> range[1]).toArray());

         for(int i = 0; i < changed.length; i++) {
            if(changed[i]) {
               closing.add(lines.get(i));
            }
         }
      }

      sql.setSQLString(sb.toString(), false);

      return query;
   }

   /**
    * Check if a uniform sql is parsed.
    * @param sql the specified uniform sql.
    * @return <tt>true</tt> if parsed, <tt>false</tt> otherwise.
    */
   public static boolean isParsedSQL(UniformSQL sql) {
      return (sql.isParseSQL() || sql.containsExpressions()) &&
         (!sql.hasSQLString() ||
          sql.getParseResult() == UniformSQL.PARSE_SUCCESS);
   }

   /**
    * Get the physical columns of an attribute.
    * @param partition the specified partition holds the attribute.
    * @param attr the specified attribute.
    * @return the physical columns of the attribute.
    */
   public static String[] getPhysicalColumns(XPartition partition,
                                             XAttribute attr) {
      String[] columns = attr.getColumns();

      for(int i = 0; i < columns.length; i++) {
         int index = columns[i].lastIndexOf('.');
         String table = columns[i].substring(0, index);
         String column = columns[i].substring(index + 1);

         if(partition.isAlias(table)) {
            table = partition.getAliasTable(table, true);
         }

         columns[i] = table + "." + column;
      }

      return columns;
   }

   /**
    * Get the tables of a logical model.
    * @param lmodel the specified logical model.
    * @param partition the specified partition.
    * @return the physical tables of a logical model.
    */
   public static String[] getTables(XLogicalModel lmodel, XPartition partition) {
      // @by stephenwebster, make key into cache unique for extended partitions.
      String partitionName = (partition.getBasePartition() != null ?
         partition.getBasePartition().getName() + "^^" + partition.getName() :
         partition.getName());
      XPartition tempPartition = partitionDataCache().get(partitionName);

      if(tempPartition == null ) {
         tempPartition = partition.applyAutoAliases();
         partitionDataCache().put(partitionName, tempPartition);
      }

      partition = tempPartition;

      Set set = new HashSet();
      Enumeration entities = lmodel.getEntities();

      while(entities.hasMoreElements()) {
         XEntity entity = (XEntity) entities.nextElement();
         Enumeration attributes = entity.getAttributes();

         while(attributes.hasMoreElements()) {
            XAttribute attribute = (XAttribute) attributes.nextElement();

            if(attribute.isExpression()) {
               continue;
            }

            String table = attribute.getTable();

            if(table == null || table.length() == 0) {
               continue;
            }

            if(partition.isAlias(table)) {
               table = partition.getAliasTable(table, true);
            }

            set.add(table);
         }
      }

      String[] tables = new String[set.size()];
      set.toArray(tables);

      return tables;
   }

   /**
    * Get the sub query column.
    */
   public static String getSubQueryColumn(String column, UniformSQL sql, String talias) {
      XSelection selection = sql.getSelection();

      if(selection.isAlias(column)) {
         return talias == null || talias.length() == 0 ? column :
            talias + "." + column;
      }

      selection = sql.getBackupSelection();

      if(selection.isAlias(column)) {
         return talias == null || talias.length() == 0 ? column :
            talias + "." + column;
      }

      boolean tableColumn = sql.isTableColumn(column);

      for(int i = 0; i < sql.getTableCount(); i++) {
         SelectTable stable = sql.getSelectTable(i);
         Object name = stable.getName();
         String alias = stable.getAlias();
         alias = alias == null || alias.length() == 0 ? name.toString() : alias;
         // the column of a table is output by its own name. On a case-sensitive helper the
         // parser stores the qualifier quoted in the text ("c".CITY for alias c), and a
         // column whose table didn't resolve (no metadata) is still qualified by the table
         // (Bug #78409)
         String prefix = getSubQueryColumnPrefix(column, alias);

         if(prefix == null && name instanceof String) {
            prefix = getSubQueryColumnPrefix(column, (String) name);
         }

         // an expression (c.a || c.b) is not a column of the table
         if(prefix != null && !tableColumn &&
            !SUB_QUERY_COLUMN_NAME.matcher(column.substring(prefix.length())).matches())
         {
            prefix = null;
         }

         if(prefix != null) {
            column = column.substring(prefix.length());
            return talias == null || talias.length() == 0 ? column :
               talias + "." + column;
         }
      }

      // a table without an alias is referenced by its last name segments (CUSTOMERS.CITY
      // from "public"."CUSTOMERS"), or by more segments than written (APP.CUSTOMERS.CITY
      // from CUSTOMERS). The parser stores such a table's alias as its full name (Bug #78409)
      for(int i = 0; i < sql.getTableCount(); i++) {
         SelectTable stable = sql.getSelectTable(i);
         Object name = stable.getName();

         if(!(name instanceof String) || !name.equals(stable.getAlias())) {
            continue;
         }

         String prefix = getSubQueryColumnSegmentPrefix(column, (String) name, tableColumn);

         if(prefix != null) {
            column = column.substring(prefix.length());
            return talias == null || talias.length() == 0 ? column :
               talias + "." + column;
         }
      }

      return column;
   }

   /**
    * Get the qualifier of a column, with its dot, if its name segments and the name segments
    * of the table end the same way. A segment matches as written or quoted.
    */
   private static String getSubQueryColumnSegmentPrefix(String column, String table,
                                                        boolean tableColumn)
   {
      List<String> tableSegments = splitSubQueryName(table);

      if(tableSegments == null) {
         return null;
      }

      List<String> qualifier = new ArrayList<>();
      int start = 0;

      for(int dot = getSubQueryNameDot(column, 0); dot >= 0;
          dot = getSubQueryNameDot(column, start))
      {
         String segment = column.substring(start, dot);

         // a qualifier is a dotted name, not an expression
         if(!SUB_QUERY_NAME_SEGMENT.matcher(segment).matches()) {
            return null;
         }

         qualifier.add(segment);
         start = dot + 1;
         String rest = column.substring(start);

         // an expression (c.a || c.b) is not a column of the table
         if(!rest.isEmpty() && isSubQueryNameSuffix(qualifier, tableSegments) &&
            (tableColumn || SUB_QUERY_COLUMN_NAME.matcher(rest).matches()))
         {
            return column.substring(0, start);
         }
      }

      return null;
   }

   /**
    * Check if the shorter of two names is the end of the other, segment by segment.
    */
   private static boolean isSubQueryNameSuffix(List<String> name1, List<String> name2) {
      int n = Math.min(name1.size(), name2.size());

      for(int i = 1; i <= n; i++) {
         String segment1 = name1.get(name1.size() - i);
         String segment2 = name2.get(name2.size() - i);

         if(!segment1.equals(segment2) &&
            !unquoteSubQueryName(segment1).equals(unquoteSubQueryName(segment2)))
         {
            return false;
         }
      }

      return n > 0;
   }

   /**
    * Split a name at the dots outside quotes, or return null if a segment is not one
    * identifier.
    */
   private static List<String> splitSubQueryName(String name) {
      List<String> segments = new ArrayList<>();
      int start = 0;

      while(true) {
         int dot = getSubQueryNameDot(name, start);
         String segment = dot < 0 ? name.substring(start) : name.substring(start, dot);

         if(!SUB_QUERY_NAME_SEGMENT.matcher(segment).matches()) {
            return null;
         }

         segments.add(segment);

         if(dot < 0) {
            return segments;
         }

         start = dot + 1;
      }
   }

   /**
    * Get the index of the next dot outside quotes ("..." or `...`), or -1.
    */
   private static int getSubQueryNameDot(String name, int from) {
      char quote = 0;

      for(int i = from; i < name.length(); i++) {
         char c = name.charAt(i);

         if(quote != 0) {
            quote = c == quote ? 0 : quote;
         }
         else if(c == '"' || c == '`') {
            quote = c;
         }
         else if(c == '.') {
            return i;
         }
      }

      return -1;
   }

   /**
    * Remove the quotes of a name segment.
    */
   private static String unquoteSubQueryName(String segment) {
      return segment.length() > 1 && (segment.charAt(0) == '"' || segment.charAt(0) == '`') ?
         segment.substring(1, segment.length() - 1) : segment;
   }

   /**
    * Get the qualifier of a column, with its dot, if it is the table, written as is or
    * quoted.
    */
   private static String getSubQueryColumnPrefix(String column, String table) {
      if(table == null || table.isEmpty()) {
         return null;
      }

      for(String prefix : new String[] { table + ".", "\"" + table + "\"." }) {
         if(column.startsWith(prefix) && column.length() > prefix.length()) {
            return prefix;
         }
      }

      return null;
   }

   // one identifier, bare or quoted
   private static final Pattern SUB_QUERY_COLUMN_NAME =
      Pattern.compile("[\\p{L}\\p{N}_$#@]+|\"[^\"]+\"");
   // one name segment, bare or quoted
   private static final Pattern SUB_QUERY_NAME_SEGMENT =
      Pattern.compile("[\\p{L}\\p{N}_$#@]+|\"[^\"]+\"|`[^`]+`");

   /**
    * Use different path split for data model folder to distinguish
    * with base data model name and model name.
    *
    * @param dataSource   the datasource path.
    * @param folder       the folder of data model.
    * @param base         the base data model name.
    * @param name         the data model name.
    * @return
    */
   public static String getDataModelDisplayPath(String dataSource, String folder,
                                                String base, String name)
   {
      if(dataSource == null || name == null) {
         return null;
      }

      String path = dataSource;

      if(folder != null) {
         path += DATAMODEL_FOLDER_SPLITER + folder;
      }

      if(base != null) {
         path += DATAMODEL_PATH_SPLITER + base;
      }

      return path + DATAMODEL_PATH_SPLITER + name;
   }

   /**
    * Gets the QUERY resource name that the permission of a logical model is stored under, in the
    * same form as <tt>ResourcePermissionService.getLogicalModelResourceName</tt> builds it for
    * the permission editors: <tt>model::dataSource</tt>, followed by
    * {@link #DATAMODEL_FOLDER_SPLITER} and the folder when the model is in a folder (Bug #77400).
    *
    * @param dataSource the data source of the logical model.
    * @param folder     the data model folder of the logical model, or null or empty if none.
    * @param lmodel     the name of the logical model.
    *
    * @return the resource name.
    */
   public static String getLogicalModelResourceName(String dataSource, String folder,
                                                    String lmodel)
   {
      String resource = lmodel + "::" + dataSource;

      if(folder != null && !folder.isEmpty()) {
         resource += DATAMODEL_FOLDER_SPLITER + folder;
      }

      return resource;
   }

   /**
    * Format an object with the specified format.
    */
   public static String format(Format format, Object val) {
      return format(format, val, false);
   }

   /**
    * Get the table alias of a table in its uniform sql.
    * @param sql the specified uniform sql.
    * @param tname the specified table name.
    * @param count the count to ignore same table names.
    * @return the table alias if any, <tt>null</tt> otherwise.
    */
   public static String getTableAlias(UniformSQL sql, String tname, int count) {
      if(!XUtil.isParsedSQL(sql)) {
         return null;
      }
      else {
         int counter = -1;

         for(int i = 0; i < sql.getTableCount(); i++) {
            SelectTable table = sql.getSelectTable(i);
            Object name = table.getName();

            if(tname.equals(name)) {
               counter++;

               if(counter >= count) {
                  return table.getAlias();
               }
            }
         }
      }

      return null;
   }

   /**
    * Get the tables of a sql.
    * @param sql the specified sql.
    * @return the tables of the sql.
    */
   public static String[] getTables(UniformSQL sql) {
      if(!XUtil.isParsedSQL(sql)) {
         return getTablesForSQLString(sql.getSQLString(),
                                                                           SQLIterator.COMMENT_TABLE);
      }
      else {
         List list = new ArrayList();

         for(int i = 0; i < sql.getTableCount(); i++) {
            SelectTable table = sql.getSelectTable(i);
            Object name = table.getName();

            // ignore sub
            if(name instanceof String) {
               list.add(name);
            }
         }

         String[] arr = new String[list.size()];
         list.toArray(arr);
         return arr;
      }
   }

   /**
    * Merge a sequence into another sequence.
    */
   public static void merge(XSequenceNode to, XSequenceNode from) {
      to.setName(from.getName());
      to.setValue(from.getValue());

      for(int i = 0; i < from.getChildCount(); i++) {
         to.addChild(from.getChild(i));
      }

      Enumeration keys = from.getAttributeNames();

      while(keys.hasMoreElements()) {
         String name = (String) keys.nextElement();

         to.setAttribute(name, from.getAttribute(name));
      }
   }

   /**
    * Check if a node is resursive under the root.
    */
   public static boolean isRecursive(XNode root, XNode node) {
      // @by larryl, a leaf node can never be recursive
      if(node.getChildCount() == 0) {
         return false;
      }

      for(XNode onode = node, pnode = node.getParent(); pnode != null &&
         onode != root; onode = pnode, pnode = pnode.getParent())
      {
         if(pnode.getName().equals(node.getName())) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if is support median function.
    */
   public static boolean supportMedian(SQLHelper helper) {
      String type = helper == null ? null : helper.getSQLHelperType();

      if("oracle".equals(type)) {
         String versionStr = helper.getProductVersion();
         int idx = versionStr.indexOf('.');
         int ver = -1;

         if(idx > 0) {
            versionStr = versionStr.substring(0, idx);
         }

         try {
            ver = Integer.parseInt(versionStr);

            if(ver >= 10) {
               return true;
            }
         }
         catch(Exception e) {
            // ignore it
         }
      }

      return false;
   }

   /**
    * Get the last component of a delimited string.
    */
   public static String getLastComponent(String name, char sep, boolean isExpression) {
      // expression, don't strip
      if(name.indexOf('(') >= 0 && name.indexOf(')') >= 0) {
         return name;
      }

      // if this is an expression instead of table.column
      if(isExpression) {
         return name;
      }

      int idx = name.lastIndexOf(sep);

      return (idx >= 0) ? name.substring(idx + 1) : name;
   }


   /**
    * Get the string representation for view.
    */
   public static final String toView(Object dataRef) {
      if(dataRef == null) {
         return null;
      }

      Class cls = dataRef.getClass();

      try {
         Method method = cls.getMethod("toView", new Class[0]);

         if(method != null) {
            return (String) method.invoke(dataRef, new Object[0]);
         }
      }
      catch(Exception ex) {
         // ignore it
      }

      return null;
   }

   /**
    * Check if a name is special.
    * @param quoteKeyword true to quote if the name matches a sql keyword.
    */
   public static final boolean isSpecialName(String str, boolean quoteKeyword,
                                             KeywordProvider provider) {
      String quote = provider == null ? "\"" : provider.getQuote();

      // a name that already looks fully wrapped (e.g. a qualified-name segment a caller
      // re-quotes, like "id" built while assembling "a"."id") is passed through as-is. This
      // is ambiguous with a raw name whose own first and last character both happen to be
      // the quote char (#77661), but callers throughout this codebase rely on this shortcut
      // for already-wrapped segments far more than the rare literal case needs it covered
      // here; the one confirmed raw-content case (quoteDot, SQLParser.g) checks for an
      // embedded quote itself before ever reaching this method.
      if(str.startsWith(quote) && str.endsWith(quote) && str.length() > 1) {
         return false;
      }

      if(provider != null && provider.isCaseSensitive()) {
         return true;
      }

      return isSpecial(str, quoteKeyword, provider);
   }

   /**
    * Check if a string contains any character in the substring.
    */
   public static final boolean isSpecial(String str, KeywordProvider provider) {
      return isSpecial(str, true, provider);
   }

   /**
    * Check if a string contains any character in the substring.
    * @param quoteKeyword true to quote if the name matches a sql keyword.
    */
   public static final boolean isSpecial(String str, boolean quoteKeyword,
                                         KeywordProvider provider) {
      int length = str.length();
      provider = provider == null ? new SQLHelper() : provider;
      String quote = provider.getQuote();

      // check for sql keyword. Only the lookup is folded, the checks below are case
      // insensitive, and a fold can change the length (İ lower-cases to i and U+0307)
      if(quoteKeyword && provider.isKeyword(str.toLowerCase(Locale.ROOT))) {
         return true;
      }

      // see isSpecialName()'s comment on this same shortcut
      if(str.startsWith(quote) && str.endsWith(quote) && length > 1) {
         return false;
      }

      for(int i = 0; i < length; i++) {
         char ic = str.charAt(i);

         // an embedded quote char must be quoted (and escaped on wrap) so it isn't read as
         // the closing delimiter when the wrapped name is reparsed (#77661)
         if(quote.indexOf(ic) >= 0) {
            return true;
         }

         switch(ic) {
         case '_': // quote alias with '_' as the first char for oracle
            if(i == 0) {
               return true;
            }

            break;
         case ' ':
         case '\n':
         case '\r':
         case '\t':
         case '$':
         case '@':
         case '&':
         case '/':
         case '\'':
         case '\\':
         case '(':
         case ')':
         case '#':
         case '*':
         case '-':
         case '+':
         case '~':
         case '`':
         case '!':
         case '%':
         case '^':
         case '=':
         case '{':
         case '}':
         case '[':
         case ']':
         case '|':
         case ':':
         case ';':
         case '<':
         case '>':
         case ',':
         case '?':
         // ideographic comma http://www.unicodemap.org/details/0x3001/index.html
         case '\u3001':
            return true;
         }
      }

      // if first char is a number, return true
      return length > 0 && Character.isDigit(str.charAt(0));
   }

   public static final boolean shouldNotQuote(String str) {
      if(str.startsWith("$(") && str.endsWith(")")) {
         return true;
      }

      // PostgreSQL positional parameter, e.g. $1, $2 -- not a quotable identifier and must
      // stay unquoted to keep its meaning as a bind parameter marker
      if(str.length() > 1 && str.charAt(0) == '$') {
         boolean allDigits = true;

         for(int i = 1; i < str.length(); i++) {
            if(!Character.isDigit(str.charAt(i))) {
               allDigits = false;
               break;
            }
         }

         if(allDigits) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if the text is a keyword-function written without parens (e.g. CURRENT_TIMESTAMP),
    * or an Oracle pseudo-column (e.g. ROWNUM, SYSDATE). It is a keyword on most databases, but
    * written unquoted it means the function, not a column, so it must not be quoted then
    * (Bug #77763). The same name written quoted ("user") is a column.
    */
   public static boolean isNiladicKeywordFunction(String str) {
      if(str == null) {
         return false;
      }

      for(String word : NILADIC_KEYWORD_FUNCTIONS) {
         if(word.equalsIgnoreCase(str)) {
            return true;
         }
      }

      return false;
   }

   private static final String[] NILADIC_KEYWORD_FUNCTIONS = {
      "current_date", "current_time", "current_timestamp", "localtime", "localtimestamp",
      "current_user", "session_user", "system_user", "user",
      // Oracle pseudo-columns, not keywords on the other databases
      "rownum", "sysdate", "rowid"
   };

   /**
    * Quote one name segment.
    * @param name the specified table/column name.
    */
   public static String quoteNameSegment(String name, KeywordProvider provider) {
      return quoteNameSegment(name, true, provider);
   }

   /**
    * Quote one name segment.
    * @param name the specified table/column name.
    */
   public static String quoteNameSegment(String name, boolean quoteKeyword,
                                         KeywordProvider provider)
   {
      return quoteNameSegment(name, quoteKeyword, provider, null);
   }

   /**
    * Quote one name segment.
    * @param name the specified table/column name.
    */
   public static String quoteNameSegment(String name, boolean quoteKeyword,
                                         KeywordProvider provider,
                                         Function<String, Boolean> checkSpecial)
   {
      // don't quote embedded variable as the text in embedded variable should
      // be inserted to sql as is (same as quoteAlias)
      if(name.startsWith("$(@")) {
         return name;
      }

      provider = provider == null ? new SQLHelper() : provider;
      String quote = provider.getQuote();
      boolean isSpecial = isSpecialName(name, quoteKeyword, provider) ||
         checkSpecial != null && checkSpecial.apply(name);

      if(!isSpecial && name.indexOf('.') < 0) {
         return name;
      }

      if(name.startsWith(quote) && name.endsWith(quote) && name.length() > 1) {
         return name;
      }

      // escape an embedded quote char by doubling it, so it isn't read as the closing
      // delimiter when the wrapped name is reparsed (#77661)
      return isSpecial || name.indexOf('.') >= 0 ?
         quote + name.replace(quote, quote + quote) + quote : name;
   }

   /**
    * Quote the name components if there is space.
    * @param name the specified table/column name.
    */
   public static String quoteName(String name, KeywordProvider provider) {
      return quoteName(name, true, provider);
   }

   /**
    * Quote the name components if there is space.
    * @param name the specified table/column name.
    * @param quoteKeyword true to quote if the name matches a sql keyword.
    */
   public static String quoteName(String name, boolean quoteKeyword,
                                  KeywordProvider provider) {
      // don't quote embedded variable as the text in embedded variable should
      // be inserted to sql as is (same as quoteAlias)
      if(name.startsWith("$(@")) {
         return name;
      }

      provider = provider == null ? new SQLHelper() : provider;
      String quote = provider.getQuote();

      if(!isSpecialName(name, quoteKeyword, provider) && name.indexOf('.') < 0) {
         return name;
      }

      if(name.startsWith(quote) && name.endsWith(quote) && name.length() > 1) {
         return name;
      }

      String[] arr = Tool.splitWithQuote(name, ".", quote.charAt(0));
      StringBuilder str = new StringBuilder();

      for(int i = 0; i < arr.length; i++) {
         if(i > 0) {
            str.append(".");
         }

         if(isSpecialName(arr[i], quoteKeyword, provider)) {
            // escape an embedded quote char by doubling it (#77661)
            str.append(quote).append(arr[i].replace(quote, quote + quote)).append(quote);
         }
         else {
            str.append(arr[i]);
         }
      }

      return str.toString();
   }

   /**
    * Quote the alias if it contains special characters.
    */
   public static String quoteAlias(String alias, KeywordProvider provider) {
      provider = provider == null ? new SQLHelper() : provider;
      String quote = null;

      // don't quote embedded variable as the text in embedded variable should
      // be inserted to sql as is
      if(alias.startsWith("$(@")) {
         return alias;
      }

      if((isSpecial(alias, provider) || alias.indexOf('.') >= 0) &&
         !isSessionVariable(alias))
      {
         quote = provider.getQuote();
      }

      if(quote != null && alias.startsWith(quote) && alias.endsWith(quote) &&
         alias.length() > 1)
      {
         return alias;
      }

      // escape an embedded quote char by doubling it (#77661)
      return quote == null || " ".equals(quote) || "".equals(quote) ?
         alias : quote + alias.replace(quote, quote + quote) + quote;
   }

   public static String getQuote(JDBCDataSource xds) {
      SQLHelper helper = SQLHelper.getSQLHelper(xds);
      return helper.getQuote();
   }

   /**
    * Check if the target name is a subquery.
    */
   public static boolean isSubQuery(String tableName) {
      if(tableName == null) {
         return false;
      }

      String table0 = tableName.toLowerCase();
      return table0.startsWith("select") &&
         (table0.indexOf(" from ") > -1 || table0.indexOf("\nfrom ") > -1);
   }

   /**
    * Check if the string is a session variable, _USER_, _ROLES_, _GROUPS_.
    */
   private static boolean isSessionVariable(String alias) {
      return "_USER_".equals(alias) || "_ROLES_".equals(alias) ||
             "_GROUPS_".equals(alias);
   }

   /**
    * Populate the choice list from the result of a query.
    */
   public static void setChoiceList(UserVariable uvar, XNode result) {
      if(result instanceof XTableNode) {
         XTableNode table = (XTableNode) result;
         List<Object> itemsV = new ArrayList<>();
         List<Object> valuesV = new ArrayList<>();

         while(table.next()) {
            int colCount = table.getColCount();

            for(int i = 0; i < 2 && i < colCount; i++) {
               if(i == 0) {
                  Object obj = table.getObject(i);
                  valuesV.add(obj);

                  if(colCount == 1) {
                     itemsV.add(obj);
                  }
               }
               else if(i == 1) {
                  itemsV.add(table.getObject(i));
               }
            }
         }

         uvar.setValues(valuesV.toArray(new Object[0]));
         uvar.setChoices(itemsV.toArray(new Object[0]));
      }
   }

   /**
    * Select a Date from the Date array.
    * @param filter The rules of selection. Its value can be SELECT_MAX(true)
    *               or SELECT_MIN.
    */
   public static Object selectDate(Object[] arr, boolean filter) {
      if(arr == null || arr.length == 0) {
         return null;
      }

      Date val = (Date) arr[0];

      for(int i = 1; i < arr.length; i++) {
         if(arr[i] == null) {
            continue;
         }

         if(filter && ((Date) arr[i]).getTime() > val.getTime() ||
            !filter && ((Date) arr[i]).getTime() < val.getTime())
         {
            val = (Date) arr[i];
         }
      }

      return val;
   }

   /**
    * Select a String from the String array.
    * @param filter The rules of selection. Its value can be SELECT_MAX(true)
    *               or SELECT_MIN.
    */
   public static Object selectString(Object[] arr, boolean filter) {
      if(arr == null || arr.length == 0) {
         return null;
      }

      String val = (String) arr[0];

      for(int i = 1; i < arr.length; i++) {
         String val2 = (String) arr[i];

         if(val2 == null) {
            continue;
         }

         int result = Tool.compare(val2, val);

         if(filter && result > 0 || !filter && result < 0) {
            val = val2;
         }
      }

      return val;
   }

   /**
    * Find variables defined in the string.
    */
   public static List<UserVariable> findVariables(String str) {
      List<UserVariable> vars = new ArrayList<>();

      if(str == null) {
         return vars;
      }

      // @by larryl, optimization
      char[] arr = str.toCharArray();

      for(int i = 0; i < arr.length; i++) {
         char ch = arr[i];
         char nch = (i < arr.length - 1) ? arr[i + 1] : ' ';
         // escape
         if(ch == '\\') {
            continue;
         }
         else if(ch == '$' && nch == '(') {
            int idx = str.indexOf(')', i + 2);

            if(idx > 0) {
               String name = str.substring(i + 2, idx).trim();

               // embed flag, stripped from name
               if(name.startsWith("@")) {
                  name = name.substring(1);
               }

               vars.add(new UserVariable(name));
               i = idx;
               continue;
            }
         }
      }

      return vars;
   }

   /**
    * Find attribute refs which are wrapped by "field['" and "']", or
    * "field('" and "')".
    *
    * @param expression the specified expression
    * @return an enumeration contains Attribute refs
    */
   public static Enumeration findAttributes(String expression) {
      ArrayList attrs = new ArrayList();

      String[] fieldFrontArray = {"field['", "field('"};
      String[] fieldBackArray = {"']", "')"};

      for(int i = 0; expression != null && i < fieldFrontArray.length; i++) {
         int startPos = expression.indexOf(fieldFrontArray[i]);
         int endPos = 0;

         StringBuilder retStr = new StringBuilder();

         while(startPos > -1) {
            retStr.append(expression.substring(0, startPos));
            endPos = expression.indexOf(fieldBackArray[i], startPos + 7);

            if(endPos > startPos) {
               String fname = expression.substring(startPos + 7, endPos).trim();
               int dot = fname.lastIndexOf('.');
               AttributeRef newAttributeRef;

               if(dot >= 0) {
                  newAttributeRef = new AttributeRef(fname.substring(0, dot),
                                                     fname.substring(dot + 1));
               }
               else {
                  newAttributeRef = new AttributeRef(null, fname);
               }

               if(!attrs.contains(newAttributeRef)) {
                  attrs.add(newAttributeRef);
               }

               retStr.append(expression.substring(startPos + 7, endPos));
               retStr.append(expression.substring(endPos + 2));
               expression = retStr.toString();
               retStr.delete(0, retStr.length() - 1);
               startPos = expression.indexOf(fieldFrontArray[i]);
            }
            else {
               break;
            }
         }
      }

      return new IteratorEnumeration(attrs.iterator());
   }

   /**
    * Parse date and return it in default formats.
    */
   public static String parseDate(String dateStr) {
      Pattern re_date;
      Pattern re_time;
      Pattern re_timestamp;
      Pattern re_time_old;
      Pattern re_timestamp_old;

      try {
         re_date = Pattern.compile(
            "\\{d\\s+\\'\\d{4}\\-\\d{2}\\-\\d{2}\\'\\}");
         re_time = Pattern.compile(
            "\\{t\\s+\\'\\d{2}\\:\\d{2}\\:\\d{2}\\.?\\d{0,3}\\'\\}");
         re_timestamp = Pattern.compile("\\{ts\\s+\\'\\d{4}" +
            "\\-\\d{2}\\-\\d{2}\\s+\\d{2}\\:\\d{2}\\:\\d{2}\\.?\\d{0,3}\\'\\}");
         re_time_old = Pattern.compile(
            "\\{d\\s+\\'\\d{2}\\:\\d{2}\\:\\d{2}\\.?\\d{0,3}\\'\\}");
         re_timestamp_old = Pattern.compile(
            "\\{d\\s+\\'\\d{4}\\-\\d{2}\\-\\d{2}\\s+" +
            "\\d{2}\\:\\d{2}\\:\\d{2}\\.?\\d{0,3}\\'\\}");

         if(re_date.matcher(dateStr).matches() ||
            re_time.matcher(dateStr).matches() ||
            re_timestamp.matcher(dateStr).matches())
         {
            return dateStr;
         }
         // handles backward compatibility
         else if(re_time_old.matcher(dateStr).matches()) {
            return ("{t " + dateStr.substring(3, dateStr.length()));
         }
         else if(re_timestamp_old.matcher(dateStr).matches()) {
            return ("{ts " + dateStr.substring(3, dateStr.length()));
         }
         else { // returns null if it is not a time format
            return null;
         }
      }
      catch(PatternSyntaxException e) {
         return null;
      }
   }

   public static String getUserName(Principal user) {
      IdentityID id = user instanceof XPrincipal ? ((XPrincipal) user).getIdentityID() : null;
      return id == null ? null : id.getName();
   }

   /**
    * Gets the roles for the user identified by the specified Principal.
    * @param user a Principal object that identifies the user.
    * @return an array of role names.
    */
   public static String[] getUserRoleNames(Principal user) {
      IdentityID[] ids = getUserRoles(user, false);
      return ids == null ? null : Arrays.stream(ids).map(id -> id.getName()).distinct().toArray(String[]::new);
   }

   /**
    * Gets the roles for the user identified by the specified Principal.
    * @param user a Principal object that identifies the user.
    * @return an array of role names.
    */
   public static IdentityID[] getUserRoles(Principal user) {
      return getUserRoles(user, false);
   }

   /**
    * Gets the roles for the user identified by the specified Principal.
    * @param user a Principal object that identifies the user.
    * @param includeOrg whether to include organization in group name.
    * @return an array of role names.
    */
   public static IdentityID[] getUserRoles(Principal user, boolean includeOrg) {
      if(user == null) {
         return new IdentityID[0];
      }

      IdentityID userID = IdentityID.getIdentityIDFromKey(user.getName());

      if(Identity.UNKNOWN_USER.equals(userID.name)) {
         if(user instanceof XPrincipal) {
            return copyRoles(((XPrincipal) user).getRoles());
         }
         else {
            return new IdentityID[0];
         }
      }

      XIdentityFinder finder = getXIdentityFinder();
      IdentityID[] userRoles = finder.getUserRoles(user);

      if(!includeOrg) {
         IdentityID[] roles = new IdentityID[userRoles.length];
         SecurityProvider provider = SecurityEngine.getSecurity().getSecurityProvider();

         if(provider != null) {
            for(int i = 0; i < userRoles.length; i++) {
               Identity identity =
                  provider.findIdentity(new DefaultIdentity(userRoles[i], Identity.ROLE));
               roles[i] = identity == null ? userRoles[i] : identity.getIdentityID();
            }

            userRoles = roles;
         }
      }

      return copyRoles(userRoles);
   }

   /**
    * Copies the array and each IdentityID in it. The finder can return the
    * principal's live roles array, and the provider its cached identities, and
    * scripts can call this method, so they must not get the live objects back
    * to mutate in place (Bug #77348), the way getUserGroups copies its result.
    */
   private static IdentityID[] copyRoles(IdentityID[] roles) {
      if(roles == null) {
         return null;
      }

      IdentityID[] result = new IdentityID[roles.length];

      for(int i = 0; i < roles.length; i++) {
         result[i] = roles[i] == null ? null :
            new IdentityID(roles[i].getName(), roles[i].getOrgID());
      }

      return result;
   }

   /**
    * Gets the groups for the user identified by the specified Principal.
    * @param user a Principal object that identifies the user.
    * @return an array of group names.
    */
   public static String[] getUserGroups(Principal user) {
      return getUserGroups(user, false);
   }

   /**
    * Gets the groups for the user identified by the specified Principal.
    *
    * <p>Always returns a fresh array, never the principal's live {@code groups}
    * field. Several callers expose the result to scripts (viewsheet
    * {@code parameter._GROUPS_}, VPM {@code groups}, and the {@code _GROUPS_}
    * query variable), and a script must not be able to mutate the live principal
    * in place through it. (Bug #77256) No caller relies on getting the live array
    * back -- every call site only reads it or stores it in a variable table.
    *
    * @param user a Principal object that identifies the user.
    * @param includeOrg whether to include organization in group name.
    * @return an array of group names (a defensive copy).
    */
   public static String[] getUserGroups(Principal user, boolean includeOrg) {
      if(user == null) {
         return new String[0];
      }

      String name = user.getName();

      if(Identity.UNKNOWN_USER.equals(name)) {
         if(user instanceof XPrincipal) {
            // clone: XPrincipal.getGroups() hands back the live array (see the
            // defensive-copy contract on this method).
            return ((XPrincipal) user).getGroups().clone();
         }
         else {
            return new String[0];
         }
      }

      XIdentityFinder finder = getXIdentityFinder();
      String[] userGroups = finder.getUserGroups(user);

      if(!includeOrg) {
         String[] groups = new String[userGroups.length];
         SecurityProvider provider = SecurityEngine.getSecurity().getSecurityProvider();

         if(provider != null) {
            for(int i = 0; i < userGroups.length; i++) {
               Identity identity =
                  provider.findIdentity(new DefaultIdentity(userGroups[i], Identity.GROUP));
               groups[i] = identity == null ? userGroups[i] : identity.getName();
            }

            userGroups = groups;
         }
      }

      // clone: finder.getUserGroups can return the principal's live in-memory
      // groups array (SRPrincipal.createUser().getGroups()), and the includeOrg /
      // no-provider paths skip the copy above (see the defensive-copy contract on
      // this method).
      return userGroups == null ? null : userGroups.clone();
   }

   public static AuthenticationProvider getSecurityProvider(String providerName) {
      SecurityEngine securityEngine = SecurityEngine.getSecurity();

      if(providerName != null && securityEngine.getAuthenticationChain().isPresent()) {
         return securityEngine.getAuthenticationChain().get().stream()
            .filter((p) -> (Catalog.getCatalog().getString(p.getProviderName()).equals(providerName)) || p.getProviderName().equals(providerName))
            .findAny()
            .orElseGet(securityEngine::getSecurityProvider);
      }

      return securityEngine.getSecurityProvider();
   }

   public static Comparator<String> getOrganizationComparator() {
      final List<String> builtinOrgs = Arrays.asList(
         Organization.getDefaultOrganizationID(),
         Organization.getSelfOrganizationID());
      Comparator<String> comp = (a, b) -> {
         int rc = a.compareTo(b);

         if(rc != 0) {
            int aIdx = builtinOrgs.indexOf(a);
            int bIdx = builtinOrgs.indexOf(b);

            if(aIdx >= 0 || bIdx >= 0) {
               aIdx = (aIdx < 0) ? 100 : aIdx;
               bIdx = (bIdx < 0) ? 100 : bIdx;
               return aIdx - bIdx;
            }
         }

         return rc;
      };

      return comp;
   }

   /**
    * Get all the users. A call a script makes itself gets only the users of the context
    * principal's current organization (Bug #77793).
    * @return all the users.
    */
   public static IdentityID[] getUsers() {
      IdentityID[] users = getXIdentityFinder().getUsers();

      if(users == null || users.length == 0 || !isScriptCall()) {
         return users;
      }

      // the identity finder lists the users of every organization, which a sheet
      // script of one organization must not see
      String orgID = OrganizationManager.getInstance()
         .getCurrentOrgID(ThreadContext.getContextPrincipal());

      return Arrays.stream(users)
         .filter(user -> user != null && Tool.equals(orgID, user.getOrgID()))
         .toArray(IdentityID[]::new);
   }

   /**
    * Whether the caller of an {@code inetsoft.uql} method is a script itself: the classes of
    * the call stack, innermost first, reach the GraalJS host interop that a script calls Java
    * through before any class that is not {@code inetsoft.uql} or JDK code. Product code in
    * between makes the call that code's. The stack decides, not
    * {@link JavaScriptEngine#isScriptThread()}, so a script function that Java calls back
    * after the script returned (a comparator, for example) is still the script's call.
    * Only meaningful when called from {@code inetsoft.uql} code, which the walk skips: called
    * from any other package it always returns false, because the walk stops at that caller.
    * Spring AOP proxy plumbing is skipped: the frames of the proxy's target, inside it, decide.
    * {@code ScriptDataSourceAccess.isScriptAccess} applies the same rule; keep the two in step.
    * A static that {@code inetsoft.uql} code also calls internally needs
    * {@link #isDirectScriptCall(Class)} instead.
    */
   public static boolean isScriptCall() {
      return StackWalker.getInstance().walk(frames -> isScriptCall(
         frames.map(StackWalker.StackFrame::getClassName).iterator()));
   }

   static boolean isScriptCall(Iterator<String> classes) {
      while(classes.hasNext()) {
         String name = classes.next();

         if(name.startsWith("com.oracle.truffle.") || name.startsWith("org.graalvm.")) {
            return true;
         }

         // Bug #78237: the plumbing of a Spring proxy, such as the @Lazy registry XEngine
         // holds. The proxy's target runs inside these frames, so its own frame decides
         if(name.startsWith("org.springframework.aop.") ||
            name.startsWith("org.springframework.cglib."))
         {
            continue;
         }

         if(!name.startsWith("inetsoft.uql.") && !name.startsWith("java.") &&
            !name.startsWith("javax.") && !name.startsWith("jdk.") &&
            !name.startsWith("sun."))
         {
            return false;
         }
      }

      return false;
   }

   /**
    * Whether a script calls a method of {@code callee} directly: the first frame above the
    * {@code callee} frames, skipping JDK code, is the GraalJS host interop that a script
    * calls Java through. Unlike {@link #isScriptCall()}, any product code in between makes
    * it a Java call, including {@code inetsoft.uql} helpers, so a static guarded this way
    * still works for the Java helpers a script calls (VSUtil.getBookmarks, XUtil.runQuery).
    * The stack decides, not {@link JavaScriptEngine#isScriptThread()}, so a script function
    * that Java calls back after the script returned is still the script's call.
    * <p>
    * {@code callee} is the class whose method guards itself, and must not be {@code XUtil}.
    * Only this helper's own {@code XUtil} frames, below the first {@code callee} frame, are
    * skipped, so an {@code XUtil} static that calls {@code callee} counts as a Java caller.
    * Called from any class other than {@code callee}, it returns false.
    */
   public static boolean isDirectScriptCall(Class<?> callee) {
      return StackWalker.getInstance().walk(frames -> isDirectScriptCall(
         callee.getName(), frames.map(StackWalker.StackFrame::getClassName).iterator()));
   }

   /**
    * The rule of {@link #isDirectScriptCall(Class)} on the whole stack, innermost first.
    */
   static boolean isDirectScriptCall(String callee, Iterator<String> classes) {
      // phase 1: this helper's own frames, up to the first callee frame
      while(true) {
         if(!classes.hasNext()) {
            return false;
         }

         String name = classes.next();

         if(name.equals(callee)) {
            break;
         }

         if(!name.equals(XUtil.class.getName()) && !isJDKFrame(name)) {
            return false;
         }
      }

      // phase 2: the first frame above the callee that is not JDK code decides
      while(classes.hasNext()) {
         String name = classes.next();

         if(name.equals(callee) || isJDKFrame(name)) {
            continue;
         }

         return name.startsWith("com.oracle.truffle.") || name.startsWith("org.graalvm.");
      }

      return false;
   }

   private static boolean isJDKFrame(String name) {
      return name.startsWith("java.") || name.startsWith("javax.") ||
         name.startsWith("jdk.") || name.startsWith("sun.");
   }

   /**
    * Add line numbering to the text.
    */
   public static String numbering(String txt) {
      StringBuilder buf = new StringBuilder();
      String[] lines = Tool.split(txt, '\n');

      for(int i = 0; i < lines.length; i++) {
         String numStr = "  " + (i + 1);

         buf.append(numStr.substring(numStr.length() - 3) + "   " + lines[i]);

         if(i < lines.length - 1) {
            buf.append("\n");
         }
      }

      return buf.toString();
   }

   /**
    * Get the query by its name.
    * @param qname the specified query name.
    * repository first.
    */
   public static XQuery getXQuery(String qname) {
      //Do not support query.
      return null;
   }

   /**
    * Check if a query is mergeable in query generator.
    * @param query the specified query.
    * @return true if the specified query is mergeable, false otherwise.
    */
   public static boolean isQueryMergeable(XQuery query) {
      // query is not a jdbc query
      if(!(query instanceof JDBCQuery)) {
         return false;
      }

      JDBCQuery jquery = (JDBCQuery) query;

      // sql is not a uniform sql
      if(!(jquery.getSQLDefinition() instanceof UniformSQL)) {
         return false;
      }

      UniformSQL sql = (UniformSQL) jquery.getSQLDefinition();

      // parse sql failed
      if(!XUtil.isParsedSQL(sql)) {
         return false;
      }

      if(sql.isLossy()) {
         return false;
      }

      JDBCDataSource ds = (JDBCDataSource) jquery.getDataSource();

      if(ds == null || ds.getDatabaseType() == JDBCDataSource.JDBC_HIVE &&
         !Drivers.getInstance().isHiveEnabled())
      {
         return false;
      }

      // queries on blacklist is not merged with binding info
      String nopushdown = SreeEnv.getProperty("jdbc.pushdown.blacklist", "");

      if(!nopushdown.isEmpty()) {
         if(nopushdown.equals("*")) {
            return false;
         }

         String[] names = Tool.split(nopushdown, ',');

         for(String name : names) {
            if(name.equals(jquery.getName())) {
               return false;
            }
         }
      }

      // if the sql string was explicitily defined embeded variable
      // we should not merge it since that variable will be removed
      // from uniform sql structure by the ui validation.
      if(sql.hasSQLString()) {
         String sqlstr = sql.getSQLString();

         try {
            Pattern p = Pattern.compile("\\$\\(\\@.+\\)");
            Matcher matcher = p.matcher(sqlstr);

            if(matcher.find()) {
               return false;
            }
         }
         catch(PatternSyntaxException exc) {
         }
      }

      Object[] grpby = sql.getGroupBy();

      // sql contains 'group by'
      if(grpby != null && grpby.length != 0) {
         return false;
      }

      // aggregate sql
      JDBCSelection sel = (JDBCSelection) sql.getSelection();
      int cnt = sel == null ? 0 : sel.getColumnCount();

      for(int i = 0; i < cnt; i++) {
         String path = sel.getColumn(i);

         if(sel.isAggregate(path)) {
            return false;
         }
      }

      return true;
   }

   /**
    * Check if is an aggregate function.
    */
   public static boolean isAggregateFunction(String op) {
      if(op == null) {
         return false;
      }

      return op.equalsIgnoreCase("SUM") || op.equalsIgnoreCase("COUNT") ||
         op.equalsIgnoreCase("MAX") || op.equalsIgnoreCase("MIN") ||
         op.equalsIgnoreCase("AVG") || op.equalsIgnoreCase("AVERAGE");
   }

   /**
    * Get the table part of a column.
    */
   public static String getTablePart(String path) {
      return getTablePart(path, null);
   }

   /**
    * Get the table part of a column.
    */
   public static String getTablePart(String path, UniformSQL sql) {
      return getTablePart(path, sql, true, true);
   }

   /**
    * Get the table part of a column.
    */
   private static String getTablePart(String path, UniformSQL sql,
                                      boolean fuzzy, boolean quote) {
      int index = path.lastIndexOf('.');

      if(index < 0) {
         return null;
      }

      SelectTable[] tables = sql == null ? null : sql.getSelectTable();
      String tname = path.substring(0, index);

      if(quote && tname.length() > 2 && tname.charAt(0) == '\"' &&
         tname.charAt(tname.length() - 1) == '\"')
      {
         tname = tname.substring(1, tname.length() - 1);
      }

      if(tables == null) {
         return tname;
      }

      boolean found = false;

      for(int j = 0; j < tables.length; j++) {
         String table_alias = tables[j].getAlias();
         Object table_name = tables[j].getName();

         if(tname.equals(table_alias)) {
            found = true;
            break;
         }

         if(tname.equals(table_name)) {
            found = true;
            break;
         }
      }

      if(found) {
         return tname;
      }

      String tname2 = getTablePart(tname, sql, false, true);

      if(tname2 != null && tname2.length() > 0) {
         return tname2;
      }

      return fuzzy ? tname : null;
   }

   /**
    * Get the column part of a column.
    */
   public static String getColumnPart(String path) {
      return getColumnPart(path, null);
   }

   /**
    * Get the column part of a column.
    */
   public static String getColumnPart(String path, UniformSQL sql) {
      SelectTable[] tables = sql == null ? null : sql.getSelectTable();

      if(tables != null && tables.length > 0) {
         String table = getTablePart(path, sql, false, false);

         if(table != null) {
            String prefix = table + '.';

            if(path.startsWith(prefix)) {
               String cname = path.substring(prefix.length());

               if(cname.length() > 2 && cname.charAt(0) == '\"' &&
                  cname.charAt(cname.length() - 1) == '\"')
               {
                  cname = cname.substring(1, cname.length() - 1);
               }

               return cname;
            }
         }
      }

      int index = path.lastIndexOf('.');

      if(index < 0) {
         return path;
      }

      int length = path.length();

      // ends with dot
      if(index == length - 1) {
         if(index == 0) {
            return path;
         }

         index = path.lastIndexOf('.', index - 1);

         if(index < 0) {
            return path;
         }
      }

      String cname = path.substring(index + 1);

      if(cname.length() > 2 && cname.charAt(0) == '\"' &&
         cname.charAt(cname.length() - 1) == '\"')
      {
         cname = cname.substring(1, cname.length() - 1);
      }

      return cname;
   }

   /**
    * Check if a sql expression is valid.
    * @param exp the specified sql expression.
    * @return <tt>true</tt> if valid, <tt>false</tt> otherwise.
    */
   public static boolean isSQLExpressionValid(String exp) {
      return isSQLExpressionValid(exp, null);
   }

   /**
    * Check if a sql expression is valid.
    * @param exp the specified sql expression.
    * @param comp the specified component to show error message.
    * @return <tt>true</tt> if valid, <tt>false</tt> otherwise.
    */
   public static boolean isSQLExpressionValid(String exp, Component comp) {
      if(exp == null || exp.length() == 0) {
         return true;
      }

      try {
         parseSQLExpressionSyntax(exp);
      }
      catch(Exception ex) {
         LOG.debug("Failed to parse SQL expression: " + exp, ex);
         return false;
      }

      /*
       * @by larryl, we shouldn't require field[] in all expressions. For
       * example an expression to return the current time in db2 would be
       * "current timestamp" and is perfectly valid
      boolean result = parser == null ? true : !parser.hasField();
      Catalog catalog = Catalog.getCatalog();

      if(!result && comp != null) {
         GuiTool.showMessageDialog(comp,
            catalog.getString("common.invalidSQLExpression"),
            catalog.getString("Invalid Expression"),
            JOptionPane.WARNING_MESSAGE);
      }

      return result;
      */
      return true;
   }

   /**
    * Parse a sql expression to check its syntax only. A scalar subquery in the expression
    * builds a UniformSQL, so a construct the model refuses throws a SemanticException though
    * the text is valid sql, and a TOP subquery throws a NullPointerException. When the parse
    * fails that way, the expression is parsed again in guessing mode, which skips every
    * action and keeps every syntax check.
    * @param exp the specified sql expression.
    * @return the lexer of the parse that succeeded.
    * @throws Exception the exception of the normal parse if the expression is invalid.
    */
   public static SQLLexer parseSQLExpressionSyntax(String exp) throws Exception {
      SQLLexer lexer = new SQLLexer(new StringReader(exp));

      try {
         new SQLParser(lexer).value_exp();
         return lexer;
      }
      catch(antlr.SemanticException | RuntimeException ex) {
         SQLLexer guessLexer = new SQLLexer(new StringReader(exp));
         SQLParser parser = new SQLParser(guessLexer);
         parser.getInputState().guessing = 1;

         try {
            parser.value_exp();
         }
         catch(Exception guessEx) {
            // report the error of the normal parse, which names the token
            throw ex;
         }

         return guessLexer;
      }
   }

   /**
    * Check if is a qualified table/column name in sql.
    * @param name the specified name.
    * @return <tt>true</tt> if yes, <tt>false</tt> otherwise.
    */
   public static boolean isQualifiedName(final String name) {
      if(name == null) {
         return true;
      }

      boolean quoted = false;
      int lindex = -1;
      int length = name.length();

      for(int i = 0; i < length; i++) {
         char c = name.charAt(i);

         // quote?
         if(c == '"') {
            if(!quoted) {
               if(i > 0) {
                  char c2 = name.charAt(i - 1);

                  if(c2 != '.') {
                     return false;
                  }
               }

               lindex = i;
            }
            else {
               if(i < name.length() - 1) {
                  char c2 = name.charAt(i + 1);

                  if(c2 != '.') {
                     return false;
                  }
               }

               if(lindex == i - 1) {
                  return false;
               }
            }

            quoted = !quoted;
            continue;
         }
         // in quote?
         else if(quoted) {
            continue;
         }
         // blank?
         else if(c == ' ') {
            if(i == 0) {
               return false;
            }

            if(i == name.length() - 1) {
               return false;
            }

            if(i > 0) {
               char c2 = name.charAt(i - 1);

               if(c2 == '.') {
                  return false;
               }
            }

            if(i < name.length() - 1) {
               char c2 = name.charAt(i + 1);

               if(c2 == '.') {
                  return false;
               }
            }

            continue;
         }
         // dot?
         else if(c == '.') {
            if(i == 0) {
               return false;
            }

            if(i == name.length() - 1) {
               return false;
            }

            if(i > 0) {
               char c2 = name.charAt(i - 1);

               if(c2 == '.') {
                  return false;
               }
            }

            if(i < name.length() - 1) {
               char c2 = name.charAt(i + 1);

               if(c2 == '.') {
                  return false;
               }
            }

            continue;
         }
         // digit
         else if(Character.isDigit(c)) {
            if(i == 0) {
               return false;
            }

            if(i > 0) {
               char c2 = name.charAt(i - 1);

               if(c2 == '.') {
                  return false;
               }
            }

            continue;
         }
         // letter/digit?
         else if(Character.isLetterOrDigit(c)) {
            continue;
         }
         // special char? pay attention to sum(col)
         else if(c == '_' || c =='$' || c == '@' || c == '&' || c == '~' ||
            c == '#' || c == '{' || c == '}' || c == '[' || c == ']' ||
            c == ':' || c == '(' || (c == ')' && i != length - 1) || c == '-')
         {
            continue;
         }
         else {
            return false;
         }
      }

      // unfinished?
      if(quoted) {
         return false;
      }

      // blank?
      if(name.length() == 0) {
         return false;
      }

      return true;
   }

   /**
    * Get an xtable header at a col index. If the header is not available,
    * "Column [col]" like "Column[3]" will be returned.
    * @param table the specified xtable.
    * @param c the specified col.
    * @return xtable header at the specified col index.
    */
   public static Object getHeader(XTable table, int c) {
      Object header = table.moreRows(0) && table.getHeaderRowCount() > 0 ?
         table.getObject(0, c) : null;

      return header == null || header.equals("") || header.toString().trim().isEmpty() ?
         getDefaultColumnName(c) : header;
   }

   /**
    * Get the default column name for a given index.
    *
    * @param idx the column index.
    *
    * @return the default column name.
    */
   public static String getDefaultColumnName(int idx) {
      return "Column [" + idx + "]";
   }

   /**
    * Get the logical models.
    * @param source the specified data source.
    * @return the logical models.
    */
   public static String[] getLogicalModels(String source) throws Exception {
      XRepository repository = XRepository.getRepository();
      XDataModel model = repository.getDataModel(source);
      List list = new ArrayList();

      if(model != null) {
         for(String name : model.getLogicalModelNames()) {
            XLogicalModel lmodel = model.getLogicalModel(name);

            if(lmodel != null) {
               list.add(name);
            }
         }
      }

      String[] arr = new String[list.size()];
      list.toArray(arr);
      return arr;
   }

   /**
    * Get the entities.
    * @param source the specified data source.
    * @param lname the specified logical model.
    * @param user the specified user.
    * @return the entities.
    */
   public static String[] getEntities(String source, String lname,
                                      Principal user, boolean hideAttributes)
                                      throws Exception {
      XRepository repository = XRepository.getRepository();
      XDataModel model = repository.getDataModel(source);
      XLogicalModel lmodel = model == null ?
         null : model.getLogicalModel(lname, user, hideAttributes);

      if(lmodel == null) {
         return new String[0];
      }

      Enumeration entities = lmodel.getEntities();
      List list = new ArrayList();

      while(entities.hasMoreElements()) {
         XEntity entity = (XEntity) entities.nextElement();
         list.add(entity.getName());
      }

      String[] arr = new String[list.size()];
      list.toArray(arr);

      return arr;
   }

   /**
    * Get the attributes.
    * @param source the specified data source.
    * @param lname the specified logical model.
    * @param ename the specified entity.
    * @param user the specified user.
    * @param vpm true to apply hidden column in vpm.
    * @return the attributes.
    */
   public static XAttribute[] getAttributes(String source, String lname,
                                            String ename, Principal user,
                   boolean hideAttributes,
                   boolean vpm)
      throws Exception
   {
      return getAttributes(source, lname, ename, user, hideAttributes,
                           vpm, null);
   }

   /**
    * Get the attributes.
    * @param source the specified data source.
    * @param lname the specified logical model.
    * @param ename the specified entity.
    * @param user the specified user.
    * @return the attributes.
    */
   public static XAttribute[] getAttributes(String source, String lname,
                                            String ename, Principal user,
                                            boolean hideAttributes,
                                            boolean vpm, VariableTable vars)
      throws Exception
   {
      XRepository repository = XRepository.getRepository();
      XDataModel model = repository.getDataModel(source);

      if(model == null) {
         return new XAttribute[0];
      }

      XLogicalModel lmodel = model.getLogicalModel(lname, user, hideAttributes);

      if(lmodel == null) {
         return new XAttribute[0];
      }

      XPartition partition = model.getPartition(lmodel.getPartition(), user);

      if(partition == null) {
         return new XAttribute[0];
      }

      // suppose that every entity and every attribute will be included
      // in the generated query, which is more like a query does
      String[] tables = getTables(lmodel, partition);
      String[] cols = getColumns(lmodel, partition);
      BiFunction<String, String, Boolean> hcolumns = null;
      List<XEntity> entities = new ArrayList<>();

      if(vpm) {
         hcolumns = VpmProcessor.getInstance().getHiddenColumnsSelector(
            tables, cols, source, partition.getName(), vars, user);
      }

      if(ename != null) {
         XEntity entity = lmodel.getEntity(ename);

         if(entity != null) {
            entities.add(entity);
         }
      }
      else {
         Enumeration<XEntity> enumeration = lmodel.getEntities();

         while(enumeration.hasMoreElements()) {
            entities.add(enumeration.nextElement());
         }
      }

      List<XAttribute> list = new ArrayList<>();

      for(int i = 0; i < entities.size(); i++) {
         XEntity entity = entities.get(i);
         Enumeration<XAttribute> attributes = entity.getAttributes();

         while(attributes.hasMoreElements()) {
            XAttribute attribute = attributes.nextElement();
            attribute.setEntity(entity.getName());
            String[] col; // alias table column has been fix to db table column
            String[] aliasCols = attribute.getColumns(); // original alias table column

            if(attribute instanceof ExpressionAttribute) {
               ExpressionAttribute exp = (ExpressionAttribute) attribute;

               if(exp.isParseable()) {
                  col = XUtil.getPhysicalColumns(partition, attribute);
               }
               else {
                  col = new String[] {};
               }
            }
            else {
               col = XUtil.getPhysicalColumns(partition, attribute);
            }

            boolean visible = true;

            for(int j = 0; j < col.length; j++) {
               // if col of database table or alias table has been hidden
               if(hcolumns != null && (hcolumns.apply(null, col[j])
                  || j < aliasCols.length && hcolumns.apply(null, aliasCols[j])))
               {
                  visible = false;
                  break;
               }
            }

            if(visible) {
               list.add(attribute);
            }
         }
      }

      XAttribute[] arr = new XAttribute[list.size()];
      list.toArray(arr);

      return arr;
   }

   /**
    * Get the compiled representation of a regular expression.
    *
    * @param expr the filter expression. This parameter is ignored if both
    *             <i>basic</i> and <i>regular</i> are <code>false</code>.
    * @param basic <code>true</code> if the expression is a basic expression.
    * @param regular <code>true</code> if the expression is a regular
    *                expression.
    *
    * @return the compiled representation of a regular expression.
    */
   public static Pattern getPattern(String expr, boolean basic, boolean regular)
   {
      Pattern re = null;

      if(basic) {
         if(expr != null) {
            StringBuilder buf = new StringBuilder().append(expr);
            int pos = 0;

            // escape all metacharacters except '*'
            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('\\', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\\\");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('.', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\.");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('?', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\?");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('+', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\+");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('[', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\[");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf(']', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\]");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('(', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\(");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf(')', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\)");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('{', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\{");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('}', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\}");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('$', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\$");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('^', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\^");
               pos += 2;
            }

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('|', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, "\\|");
               pos += 2;
            }

            // replace '*' with '.*'

            pos = 0;

            while(pos < buf.length() &&
               (pos = buf.toString().indexOf('*', pos)) >= 0)
            {
               buf.replace(pos, pos + 1, ".*");
               pos += 2;
            }

            String str = buf.toString();

            // allow matching any part of the name
            if(!str.startsWith("^")) {
               str = ".*" + str;
            }

            if(!str.endsWith("$")) {
               str = str + ".*";
            }

            try {
               re = Pattern.compile(str, Pattern.CASE_INSENSITIVE);
            }
            catch(Exception exc) {
               throw new IllegalArgumentException(
                  Catalog.getCatalog().getString("Invalid filter expression"));
            }
         }
      }
      else if(regular) {
         if(expr != null) {
            try {
               re = Pattern.compile(expr, Pattern.CASE_INSENSITIVE);
            }
            catch(Exception exc) {
               throw new IllegalArgumentException(
                  Catalog.getCatalog().getString("Invalid filter expression"));
            }
         }
      }

      return re;
   }

   /**
    * Remove the useless tables.
    */
   public static void removeTable(XQuery query, UniformSQL usql,
                                  VariableTable params) {
      if(usql == null || usql.hasSQLString()) {
         return;
      }

      // remove useless join table if remove.useless.joinTable is true
      if(!"true".equals(SreeEnv.getProperty("remove.useless.joinTable"))) {
         return;
      }

      XDataSource ds = query.getDataSource();
      SQLHelper helper = SQLHelper.getSQLHelper(ds);
      removeTable(query, usql, params, helper);
   }

   /**
    * Remove the useless tables.
    */
   private static void removeTable(XQuery query, UniformSQL usql,
                                   VariableTable params, SQLHelper helper) {
      SelectTable[] tables = usql.getSelectTable();

      // handle sub queries recursively
      for(int i = 0; i < tables.length; i++) {
         Object table = tables[i].getName();

         if(table instanceof UniformSQL) {
            removeTable(query, (UniformSQL) table, params, helper);
         }
      }

      // only one table? do nothing
      if(tables.length <= 1) {
         return;
      }

      boolean removed;

      do {
         tables = usql.getSelectTable();
         removed = false;

         for(int i = tables.length - 1; i >= 0; i--) {
            SelectTable stable = tables[i];
            Object tname = stable.getName();
            String talias = stable.getAlias();

            // correct table alias
            if(talias == null || talias.length() == 0) {
               talias = tname.toString();
            }

            // if table is not used
            if(!isTableUsed(usql, tname, talias, helper)) {
               removed = removeTable0(usql, tname, talias, helper) || removed;
            }
         }
      }
      while(removed);
   }

   /**
    * Check if table is used in sql.
    */
   private static boolean isTableUsed(UniformSQL sql, Object tname,
                                      String talias, SQLHelper helper) {
      // 1. used in selection?
      XSelection select = sql.getSelection();

      for(int i = 0; i < select.getColumnCount(); i++) {
         String col = select.getColumn(i);

         if(isTableUsed(col, talias, tname, helper, true)) {
            return true;
         }
      }

      // 2. used in where?
      XFilterNode filter = sql.getWhere();

      if(isTableUsedInWhere(filter, tname, talias, helper)) {
         return true;
      }

      // 3. used in group by?
      Object[] groups = sql.getGroupBy();

      for(int i = 0; groups != null && i < groups.length; i++) {
         String group = groups[i] + "";

         if(isTableUsed(group, talias, tname, helper, true)) {
            return true;
         }
      }

      // 4. used in having?
      filter = sql.getHaving();

      if(isTableUsedInWhere(filter, tname, talias, helper)) {
         return true;
      }

      // 5. used in order by?
      Object[] orders = sql.getOrderByFields();

      for(int i = 0; orders != null && i < orders.length; i++) {
         String order = orders[i] + "";

         if(isTableUsed(order, talias, tname, helper, true)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if table is used in the specified column.
    */
   private static boolean isTableUsed(String col, String talias, Object tname,
                                      SQLHelper helper, boolean prefix) {
      if(col == null || col.length() == 0) {
         return false;
      }

      if(prefix && col.indexOf(talias + ".") >= 0) {
         return true;
      }
      else if(!prefix && col.equals(talias)) {
         return true;
      }

      if(prefix && tname instanceof String && col.indexOf(tname + ".") >= 0) {
         return true;
      }
      else if(!prefix && tname instanceof String && col.equals(tname)) {
         return true;
      }

      talias = quoteAlias(talias, helper);

      if(prefix && col.indexOf(talias + ".") >= 0) {
         return true;
      }
      else if(!prefix && col.equals(talias)) {
         return true;
      }

      if(tname instanceof String) {
         tname = quoteName((String) tname, helper);

         if(prefix && tname instanceof String && col.indexOf(tname + ".") >= 0) {
            return true;
         }
         else if(!prefix && tname instanceof String && col.equals(tname)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if table is used in the specified filter.
    */
   private static boolean isTableUsedInWhere(XFilterNode filter, Object tname,
                                             String talias, SQLHelper helper) {
      return isTableUsedInWhere(filter, tname, talias, helper, false);
   }

   /**
    * Check if table is used in the specified filter.
    * @param negated true if the filter is under a negated set.
    */
   private static boolean isTableUsedInWhere(XFilterNode filter, Object tname,
                                             String talias, SQLHelper helper,
                                             boolean negated) {
      if(filter == null) {
         return false;
      }

      if(filter instanceof XSet) {
         XSet set = (XSet) filter;
         negated = negated || set.isIsNot();

         for(int i = 0; i < set.getChildCount(); i++) {
            XFilterNode node = (XFilterNode) set.getChild(i);

            if(isTableUsedInWhere(node, tname, talias, helper, negated)) {
               return true;
            }
         }
      }
      // join? do not consider it, unless it's under a negated set, where it's
      // a condition, e.g. "not (a.id = b.k and a.k = 1)"
      else if(filter instanceof XJoin && !negated) {
         return false;
      }
      else if(filter instanceof XUnaryCondition) {
         XUnaryCondition cond = (XUnaryCondition) filter;
         XExpression exp = cond.getExpression1();
         String col = exp == null ? "" : exp.getValue() + "";

         if(isTableUsed(col, talias, tname, helper, true)) {
            return true;
         }
      }
      else if(filter instanceof XBinaryCondition) {
         XBinaryCondition bcond = (XBinaryCondition) filter;
         XExpression exp = bcond.getExpression1();
         String col = exp == null ? "" : exp.getValue() + "";

         if(isTableUsed(col, talias, tname, helper, true)) {
            return true;
         }

         exp = bcond.getExpression2();
         col = exp == null ? "" : exp.getValue() + "";

         if(isTableUsed(col, talias, tname, helper, true)) {
            return true;
         }
      }
      else if(filter instanceof XTrinaryCondition) {
         XTrinaryCondition cond = (XTrinaryCondition) filter;
         XExpression exp = cond.getExpression1();
         String col = exp == null ? "" : exp.getValue() + "";

         if(isTableUsed(col, talias, tname, helper, true)) {
            return true;
         }

         exp = cond.getExpression2();
         col = exp == null ? "" : exp.getValue() + "";

         if(isTableUsed(col, talias, tname, helper, true)) {
            return true;
         }

         exp = cond.getExpression3();
         col = exp == null ? "" : exp.getValue() + "";

         if(isTableUsed(col, talias, tname, helper, true)) {
            return true;
         }
      }
      else if(filter instanceof XExpressionCondition) {
         XExpressionCondition cond = (XExpressionCondition) filter;
         XExpression exp = cond.getExpression();
         String col = exp == null ? "" : exp.getValue() + "";

         if(isTableUsed(col, talias, tname, helper, true)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Remove table internally.
    */
   private static boolean removeTable0(UniformSQL sql, Object tname,
                                       String talias, SQLHelper helper) {
      XFilterNode filter = sql.getWhere();
      List pairs = getJoins(filter, sql, tname, talias, helper,
                            new ArrayList());

      // if the table joins with two tables, we take is as a bridge
      if(pairs.size() >= 2) {
         return false;
      }
      else if(pairs.size() == 1) {
         XJoin join = (XJoin) pairs.get(0);
         Collection joins = sql.getOriginalJoins();

         // do not remove original joins
         if(joins != null && joins.contains(join)) {
            return false;
         }

         String table = join.getTable1(sql);
         boolean leftTable = isTableUsed(table, talias, tname, helper, false);
         String op = join.getOp();
         boolean outer = leftTable ? op != null && op.endsWith("=*") :
            op != null && op.startsWith("*=");

         // do not remove non-outer join if remove outer join only
         if(!outer && "true".equals(
            SreeEnv.getProperty("remove.outerJoin.only")))
         {
            return false;
         }
      }

      // remove it from tables
      sql.removeTable(talias);

      // remove it from joins
      removeTableInWhere(filter, sql, tname, talias, helper);
      return true;
   }

   /**
    * Get the join pairs of the table to be removed.
    */
   private static List getJoins(XFilterNode filter, UniformSQL sql,
                                Object tname, String talias,
                                SQLHelper helper, List pairs) {
      if(!(filter instanceof XSet)) {
         if(filter instanceof XJoin) {
            XJoin join = (XJoin) filter;
            String table = join.getTable1(sql);
            boolean found = isTableUsed(table, talias, tname, helper, false);

            if(found) {
               String pair = join.getTable2(sql);

               if(pair != null && pair.length() > 0 && !pairs.contains(join)) {
                  pairs.add(join);
               }
            }

            if(!found) {
               table = join.getTable2(sql);
               found = isTableUsed(table, talias, tname, helper, false);

               if(found) {
                  String pair = join.getTable1(sql);

                  if(pair != null && pair.length() > 0 && !pairs.contains(join))
                  {
                     pairs.add(join);
                  }
               }
            }
         }

         return pairs;
      }

      XSet set = (XSet) filter;

      for(int i = set.getChildCount() - 1; i >= 0; i--) {
         XFilterNode node = (XFilterNode) set.getChild(i);

         if(node instanceof XSet) {
            getJoins(node, sql, tname, talias, helper, pairs);
         }
         else if(node instanceof XJoin) {
            getJoins(node, sql, tname, talias, helper, pairs);
         }
      }

      return pairs;
   }

   /**
    * Check if table is used in the specified filter.
    */
   private static void removeTableInWhere(XFilterNode filter, UniformSQL sql,
                                          Object tname, String talias,
                                          SQLHelper helper) {
      if(!(filter instanceof XSet)) {
         if(filter instanceof XJoin) {
            XJoin join = (XJoin) filter;
            String table = join.getTable1(sql);
            boolean found = isTableUsed(table, talias, tname, helper, false);

            if(!found) {
               table = join.getTable2(sql);
               found = isTableUsed(table, talias, tname, helper, false);
            }

            if(found) {
               sql.setWhere(null);
            }
         }

         return;
      }

      XSet set = (XSet) filter;

      for(int i = set.getChildCount() - 1; i >= 0; i--) {
         XFilterNode node = (XFilterNode) set.getChild(i);

         if(node instanceof XSet) {
            removeTableInWhere(node, sql, tname, talias, helper);
         }
         else if(node instanceof XJoin) {
            XJoin join = (XJoin) node;
            String table = join.getTable1(sql);
            boolean found = isTableUsed(table, talias, tname, helper, false);

            if(!found) {
               table = join.getTable2(sql);
               found = isTableUsed(table, talias, tname, helper, false);
            }

            if(found) {
               set.removeChild(i);
            }
         }
      }
   }

   /**
    * Set condition to a true condition if one of parameters in it has no value.
    * @deprecated should use the next method.
    */
   @Deprecated
   public static boolean validateConditions(XQuery query, UniformSQL usql, VariableTable params) {
      return validateConditions(query, usql, params, true);
   }

   /**
    * Set condition to a true condition if one of parameters in it has no value.
    */
   public static boolean validateConditions(XQuery query, UniformSQL usql, VariableTable params,
                                            boolean include)
   {
      return validateConditions(query, usql, params, include, false);
   }
   /**
    * Set condition to a true condition if one of parameters in it has no value.
    * @forVpm true if this validation is for vpm conditions, else false.
    */
   public static boolean validateConditions(XQuery query, UniformSQL usql,
                                            VariableTable params, boolean include,
                                            boolean forVpm)
   {
      JDBCDataSource source = null;

      for(UniformSQL sql = usql; sql != null && source == null; sql = sql.getParent()) {
         source = sql.getDataSource();
      }

      return validateConditions0(query, usql, params, include, !forVpm, source);
   }

   /**
    * Rewrite only the sentinel parameters (NULL_VALUE, EMPTY_STRING and NULL_STRING) of a
    * query, in place, and tell whether the sql generated from it changed.
    * <ul>
    * <li>The query must be a private copy whose structure is the whole query: parsed, not
    * lossy, with its sql string cleared ({@link UniformSQL#clearSQLString}). A query that
    * still holds a sql string is not changed and <tt>false</tt> is returned, as
    * {@link #validateConditions} returns early for it.</li>
    * <li>Only the sentinel rewrite runs. A condition with a parameter that has no value is
    * kept, the parameter binds SQL NULL (the same as <tt>forVpm = true</tt>).</li>
    * <li>The positions rewritten are the ones {@link #validateConditions} rewrites when it
    * keeps the unset conditions: the WHERE/HAVING comparison operands, FROM derived tables,
    * select-list scalar subqueries and the subqueries of WHERE/HAVING conditions (e.g.
    * <tt>x in (select ...)</tt>).</li>
    * <li>Whether anything is rewritten is decided by comparing the sql generated before and
    * after the rewrite, so the result is <tt>true</tt> exactly when the sql sent to the
    * database changes, whatever position the rewrite reached.</li>
    * </ul>
    * @param usql the private copy of the query to rewrite.
    * @param params the parameter values.
    * @return <tt>true</tt> if the generated sql changed.
    */
   public static boolean rewriteSentinels(UniformSQL usql, VariableTable params) {
      if(usql == null || params == null || usql.hasSQLString()) {
         return false;
      }

      JDBCDataSource source = null;

      for(UniformSQL sql = usql; sql != null && source == null; sql = sql.getParent()) {
         source = sql.getDataSource();
      }

      String before = usql.getSQLString();
      validateConditions0(null, usql, params, true, false, source);
      usql.clearCachedString();
      return !Tool.equals(before, usql.getSQLString());
   }

   /**
    * Check if the sql refers to a parameter, as <tt>$(name)</tt> anywhere in the text (quoted
    * or not), whose value is a sentinel (NULL_VALUE, EMPTY_STRING or NULL_STRING, or a
    * one-element array of one). An embedded <tt>$(@name)</tt> is not counted. It's a cheap
    * superset check that doesn't depend on which operand shapes the rewrite handles.
    */
   public static boolean hasSentinelParameter(String sql, VariableTable params) {
      if(sql == null || params == null || !sql.contains("$(")) {
         return false;
      }

      Matcher matcher = SQL_PARAMETER.matcher(sql);

      while(matcher.find()) {
         if(getSpecificValue(params, matcher.group(1)) != null) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if the sql has a comment the database runs or reads: an optimizer hint
    * (<tt>/*+</tt>, <tt>--+</tt>) or a MySQL/MariaDB executable comment (<tt>/*!</tt>,
    * <tt>/*M!</tt>). The sql generated from a parsed query drops comments, so sql with one of
    * these must be sent as written.
    */
   public static boolean hasExecutableComment(String sql) {
      return sql != null && (sql.contains("/*+") || sql.contains("--+") ||
         sql.contains("/*!") || sql.contains("/*M!"));
   }

   // the sql with each run of white space as one space. A literal is generated as written, so
   // two generations of the same literal are changed the same way.
   private static String normalizeSpaces(String sql) {
      return sql == null ? null : sql.replaceAll("\\s+", " ").trim();
   }

   // a $(name) reference anywhere in sql text, quoted or not (not $(@name)), for
   // hasSentinelParameter. Kept apart from the operand patterns (SPECIFIC_VARIABLE etc.) so
   // that a change to them doesn't narrow the check.
   private static final Pattern SQL_PARAMETER = Pattern.compile("\\$\\(([^()$@]+)\\)");

   /**
    * Rewrite the conditions with a sentinel parameter, and remove the conditions with a
    * parameter without a value.
    * @param removeUnset <tt>false</tt> to keep the conditions with a parameter without a value.
    * @param source the data source of the query, which a derived table or subquery gets when
    * it's generated.
    */
   private static boolean validateConditions0(XQuery query, UniformSQL usql,
                                              VariableTable params, boolean include,
                                              boolean removeUnset, JDBCDataSource source)
   {
      if(usql.hasSQLString()) {
         return false;
      }

      if(usql.getDataSource() != null) {
         source = usql.getDataSource();
      }

      boolean changed = false;
      SelectTable[] tables = usql.getSelectTable();

      for(int i = 0; i < tables.length; i++) {
         Object table = tables[i].getName();

         if(table instanceof UniformSQL) {
            changed = validateConditions0(query, (UniformSQL) table, params, include,
                                          removeUnset, source) || changed;
         }
      }

      validateSelectList(query, usql, params, include, removeUnset, source);
      validateOrderBy(query, usql, params, include, removeUnset, source);

      // the operands with subqueries rewritten by processSpecificCondition
      Map<XExpression, OperandInfo> operands = new IdentityHashMap<>();
      XFilterNode condition = usql.getWhere();

      if(condition instanceof XBinaryCondition || condition instanceof XTrinaryCondition ||
         condition instanceof XSet)
      {
         if(processSpecificCondition(query, usql, condition, params, include, removeUnset,
                                     false, source, operands))
         {
            // a bare condition root is replaced, continue with the live tree
            condition = usql.getWhere();
         }
      }

      // the removing pass walks the condition subqueries in removeNoParamConditions
      if(!removeUnset) {
         rewriteConditionSubqueries(query, condition, params, include, source);
      }

      // don't remove null paramter for vpm conditions, then variables in vpm condition
      // will not to be removed.
      if(removeUnset) {
         ChangedInfo info = removeNoParamConditions(query, condition, params, include,
                                                    operands);
         changed = info.changed || changed;

         if(info.empty) {
            usql.setWhere(null);
         }
         else if(condition instanceof XSet && condition.getChildCount() == 1) {
            changed = true;
         }
      }

      condition = usql.getHaving();

      if(condition instanceof XBinaryCondition || condition instanceof XTrinaryCondition ||
         condition instanceof XSet)
      {
         if(processSpecificCondition(query, usql, condition, params, include, removeUnset,
                                     true, source, operands))
         {
            condition = usql.getHaving();
         }
      }

      if(!removeUnset) {
         rewriteConditionSubqueries(query, condition, params, include, source);
      }

      if(removeUnset) {
         ChangedInfo info = removeNoParamConditions(query, condition, params, include,
                                                    operands);
         changed = info.changed || changed;

         if(info.empty) {
            usql.setHaving(null);
         }
         else if(condition instanceof XSet && condition.getChildCount() == 1) {
            XFilterNode child = (XFilterNode) condition.getChild(0);

            // keep the negation of the removed set, not (y and <unset>) is not (y)
            if(condition.isIsNot()) {
               child.setIsNot(!child.isIsNot());
            }

            usql.setHaving(child);
            changed = true;
         }
      }

      // always drop the cached sql string. A sentinel rewrite is not reported as changed
      // (isNullParam() treats a changed sub-query as one without a condition), so a cached
      // ancestor of a rewritten derived table would otherwise keep the old string.
      usql.clearCachedString();

      return changed;
   }

   /**
    * Rewrite the sentinel parameters in the scalar subqueries of the select list. The parser
    * keeps such a subquery as the text of its column, which names the column and orders the
    * columns of the sorted sql, so the text is kept and the rewritten subquery is generated in
    * its place (Bug #77620). The condition of an unset parameter is removed only if the
    * subquery returns one row anyway (see rewriteSubqueryText).
    */
   private static void validateSelectList(XQuery query, UniformSQL usql, VariableTable params,
                                          boolean include, boolean removeUnset,
                                          JDBCDataSource source)
   {
      if(!(usql.getSelection() instanceof JDBCSelection)) {
         return;
      }

      JDBCSelection selection = (JDBCSelection) usql.getSelection();

      for(int i = 0; i < selection.getColumnCount(); i++) {
         // the sql of an earlier run is for other parameter values
         selection.setColumnSQL(i, null);
         String sql = rewriteSubqueryText(query, selection.getColumn(i), params, include,
                                          removeUnset, source);

         if(sql != null) {
            selection.setColumnSQL(i, sql);
         }
      }
   }

   /**
    * Rewrite the sentinel parameters in the scalar subqueries of the order by list. The parser
    * keeps such a subquery as the text of its item, which is matched to the select list and
    * orders the columns of the sorted sql, so the text is kept and the rewritten subquery is
    * generated in its place (Bug #77706). It is rewritten as the same subquery in the select
    * list is, an unset parameter included.
    */
   private static void validateOrderBy(XQuery query, UniformSQL usql, VariableTable params,
                                       boolean include, boolean removeUnset,
                                       JDBCDataSource source)
   {
      Object[] fields = usql.getOrderByFields();

      for(int i = 0; fields != null && i < fields.length; i++) {
         // the sql of an earlier run is for other parameter values
         usql.setOrderBySQL(i, null);

         if(!(fields[i] instanceof String)) {
            continue;
         }

         String sql = rewriteSubqueryText(query, (String) fields[i], params, include,
                                          removeUnset, source);

         if(sql != null) {
            usql.setOrderBySQL(i, sql);
         }
      }
   }

   /**
    * Rewrite the sentinel parameters in the subqueries of the conditions, e.g.
    * <tt>x in (select ...)</tt>, <tt>exists (select ...)</tt> or <tt>x = (select ...)</tt>,
    * for the pass that keeps the conditions with an unset parameter (a VPM condition, a
    * select-list or order by subquery that is not single-row, {@link #rewriteSentinels}). The
    * pass that removes them reaches these subqueries in removeNoParamConditions. A condition
    * is never removed here, in a VPM condition that would drop a row-security filter
    * (Bug #77706).
    * <p>
    * A subquery kept as a sql string (a VPM condition's subquery is saved unparsed) is parsed
    * into a copy, and replaced by the copy only if the rewrite changes its sql. The string is
    * kept as it is when it has no sentinel parameter, isn't parsed completely, embeds a
    * parameter (<tt>$(@name)</tt>), has an optimizer hint or a MySQL/MariaDB executable
    * comment, which the generated sql would drop ({@link #hasExecutableComment}), or when the
    * generated sql doesn't parse back to itself. Other comments are dropped from a rewritten
    * subquery.
    */
   private static void rewriteConditionSubqueries(XQuery query, XNode node,
                                                  VariableTable params, boolean include,
                                                  JDBCDataSource source)
   {
      if(node instanceof XSet) {
         for(int i = 0; i < node.getChildCount(); i++) {
            rewriteConditionSubqueries(query, node.getChild(i), params, include, source);
         }
      }
      else if(node instanceof XUnaryCondition) {
         XUnaryCondition una = (XUnaryCondition) node;
         XExpression exp = rewriteConditionSubquery(query, una.getExpression1(), params,
                                                    include, source);

         if(exp != null) {
            una.setExpression1(exp);
         }
      }
      else if(node instanceof XBinaryCondition) {
         XBinaryCondition bin = (XBinaryCondition) node;
         XExpression exp = rewriteConditionSubquery(query, bin.getExpression1(), params,
                                                    include, source);

         if(exp != null) {
            bin.setExpression1(exp);
         }

         exp = rewriteConditionSubquery(query, bin.getExpression2(), params, include, source);

         if(exp != null) {
            bin.setExpression2(exp);
         }
      }
      else if(node instanceof XTrinaryCondition) {
         XTrinaryCondition tri = (XTrinaryCondition) node;
         XExpression exp = rewriteConditionSubquery(query, tri.getExpression1(), params,
                                                    include, source);

         if(exp != null) {
            tri.setExpression1(exp);
         }

         exp = rewriteConditionSubquery(query, tri.getExpression2(), params, include, source);

         if(exp != null) {
            tri.setExpression2(exp);
         }

         exp = rewriteConditionSubquery(query, tri.getExpression3(), params, include, source);

         if(exp != null) {
            tri.setExpression3(exp);
         }
      }
   }

   /**
    * Rewrite the parameters in the text of a scalar subquery that the parser keeps as text
    * (a select list column or an order by item). Every such text goes through here, so the
    * same subquery in the select list and the order by list gets the same sql.
    * <p>
    * The sentinel parameters are rewritten. If removeUnset, the conditions with a parameter
    * without a value are removed only if the subquery returns one row anyway (isSingleRow,
    * e.g. select count(*) from ... without group by). In any other subquery the condition is
    * kept and the parameter is bound as NULL, removing it could make the subquery return more
    * than one row (Bug #77706).
    * @param text the text, as the parser generates it.
    * @param removeUnset <tt>false</tt> to keep the conditions with a parameter without a value.
    * @return the rewritten sql of the subquery, or <tt>null</tt> if the text isn't such a
    * subquery or is not changed.
    */
   private static String rewriteSubqueryText(XQuery query, String text, VariableTable params,
                                             boolean include, boolean removeUnset,
                                             JDBCDataSource source)
   {
      if(text == null || !text.contains("$(")) {
         return null;
      }

      UniformSQL sub = UniformSQL.parseSelectListSubquery(text, source);

      if(sub == null) {
         return null;
      }

      // not reported as changed: the change is in a select column or an order by item, which
      // doesn't decide if the enclosing query (e.g. an IN subquery) still has a condition
      validateConditions0(query, sub, params, include, removeUnset && isSingleRow(sub),
                          source);
      String sql = UniformSQL.getSelectListSubqueryText(sub);
      return sql.equals(text) ? null : sql;
   }

   /**
    * Rewrite the sentinel parameters of a condition operand that is a subquery, keeping the
    * conditions with an unset parameter.
    * @return a new operand holding the rewritten copy of a subquery kept as a sql string, or
    * <tt>null</tt> if the operand is kept (a parsed subquery is rewritten in place).
    */
   private static XExpression rewriteConditionSubquery(XQuery query, XExpression exp,
                                                       VariableTable params, boolean include,
                                                       JDBCDataSource source)
   {
      if(exp == null || !(exp.getValue() instanceof UniformSQL)) {
         return null;
      }

      UniformSQL sub = (UniformSQL) exp.getValue();

      if(!sub.hasSQLString()) {
         validateConditions0(query, sub, params, include, false, source);
         return null;
      }

      String sql = sub.getSQLString();

      if(sql.contains("$(@") || !hasSentinelParameter(sql, params) ||
         hasExecutableComment(sql))
      {
         return null;
      }

      try {
         JDBCDataSource ds = sub.getDataSource() != null ? sub.getDataSource() : source;
         UniformSQL copy = UniformSQL.parseSubquery(sql, ds);

         if(copy == null || !rewriteSentinels(copy, params)) {
            return null;
         }

         // the generated sql must mean what the structure does. A generated text that parses
         // to another structure (e.g. a - -1 generated as a-- 1, which comments out the rest
         // of the line) could drop a row-security predicate, keep the sql as written. The
         // generator pads some operators, so the texts are compared without the extra spaces.
         String generated = copy.getSQLString();
         UniformSQL reparsed = UniformSQL.parseSubquery(generated, ds);

         if(reparsed == null || !normalizeSpaces(generated).equals(
            normalizeSpaces(reparsed.getSQLString())))
         {
            LOG.debug("The rewritten subquery doesn't parse to itself, the sql is sent as " +
                      "written: {}", sql);
            return null;
         }

         XExpression nexp = (XExpression) exp.clone();
         nexp.setValue(copy, exp.getType());
         return nexp;
      }
      catch(Exception ex) {
         LOG.debug("Failed to rewrite the sentinel parameters of a subquery, the sql is " +
                   "sent as written: {}", sql, ex);
         return null;
      }
   }

   /**
    * Check if condition has param with special value
    * 'NULL_VALUE', 'EMPTY_STRING' or 'NULL_STRING', and rewrite that condition
    * in place. Other conditions in the clause and the negation are kept.
    * @param usql use to set the where/having condition when it is a bare condition.
    * @param condition the root of the where/having condition.
    * @param params, variable parameter which is user entered, if has a
    * special value, then process it.
    * @return true if a condition is rewritten.
    */
   private static boolean processSpecificCondition(XQuery query, UniformSQL usql,
      XFilterNode condition, VariableTable params, boolean include, boolean removeUnset,
      boolean isHaving, JDBCDataSource source, Map<XExpression, OperandInfo> operands)
   {
      if(condition instanceof XBinaryCondition || condition instanceof XTrinaryCondition) {
         XFilterNode filterNode = processSpecificCondition(query, condition, params, include,
                                                           removeUnset, source, operands);

         if(filterNode == null) {
            return false;
         }

         // the condition is the clause root
         if(isHaving) {
            usql.setHaving(filterNode);
         }
         else {
            usql.setWhere(filterNode);
         }

         return true;
      }
      else if(condition instanceof XSet) {
         return processSpecificCondition(query, (XSet) condition, params, include,
                                         removeUnset, source, operands);
      }

      return false;
   }

   /**
    * Replace the conditions in the set (and nested sets) that use a parameter with a
    * special value, at the same position.
    */
   private static boolean processSpecificCondition(XQuery query, XSet set,
                                                   VariableTable params, boolean include,
                                                   boolean removeUnset,
                                                   JDBCDataSource source,
                                                   Map<XExpression, OperandInfo> operands)
   {
      boolean changed = false;

      for(int i = 0; i < set.getChildCount(); i++) {
         XNode node = set.getChild(i);

         if(node instanceof XBinaryCondition || node instanceof XTrinaryCondition) {
            XFilterNode filterNode = processSpecificCondition(
               query, (XFilterNode) node, params, include, removeUnset, source, operands);

            if(filterNode != null) {
               set.setChild(i, filterNode);
               changed = true;
            }
         }
         else if(node instanceof XSet) {
            changed = processSpecificCondition(query, (XSet) node, params, include,
                                               removeUnset, source, operands) || changed;
         }
      }

      return changed;
   }

   /**
    * Rewrite the parameters of a binary or trinary condition: in the subqueries of its
    * expression operands (Bug #77706), then the sentinels in the condition itself.
    * @return the new condition, or null if nothing is rewritten.
    */
   private static XFilterNode processSpecificCondition(XQuery query, XFilterNode node,
                                                       VariableTable params,
                                                       boolean include,
                                                       boolean removeUnset,
                                                       JDBCDataSource source,
                                                       Map<XExpression, OperandInfo> operands)
   {
      XFilterNode node2 = rewriteOperandSubqueries(query, node, params, include, removeUnset,
                                                   source, operands);
      XFilterNode filterNode = createSpecificCondition(node2 == null ? node : node2, params);
      return filterNode != null ? filterNode : node2;
   }

   /**
    * Rewrite the parameters in the subqueries of the expression operands of a condition,
    * e.g. a.id = 0 + (select ...) or a.id = ANY (select ...). The parser keeps such a
    * subquery only as the text of the operand, so no condition walk sees it (Bug #77706).
    * The sentinel parameters are rewritten. If removeUnset, the conditions with a parameter
    * without a value are removed from the subqueries too, in the same parsed subquery:
    * <ul>
    * <li>ANY/SOME/ALL (select ...) is handled as IN (select ...): the condition of the
    * parameter is removed from the subquery, and the whole condition is dropped if the
    * subquery has no condition left.</li>
    * <li>A scalar subquery that returns one row anyway (isSingleRow) has the condition of the
    * parameter removed, and the condition is kept.</li>
    * <li>Any other scalar subquery keeps the condition of the parameter, which is NULL, and
    * the condition is kept. Removing it could make the subquery return more than one row.
    * </li>
    * </ul>
    * A parameter without a value outside the subqueries drops the whole condition, as for any
    * other operand, which removeNoParamConditions checks with the operand text without the
    * subqueries.
    * @param operands the information of the operands with subqueries, filled in for
    * removeNoParamConditions, by the operand in the returned (or the given) condition.
    * @return a copy of the condition with the rewritten operands, or null if nothing is
    * rewritten.
    */
   private static XFilterNode rewriteOperandSubqueries(XQuery query, XFilterNode node,
                                                       VariableTable params,
                                                       boolean include,
                                                       boolean removeUnset,
                                                       JDBCDataSource source,
                                                       Map<XExpression, OperandInfo> operands)
   {
      OperandSubqueries[] subqueries = getOperandSubqueries(query, node, params, include,
                                                            source);

      if(subqueries == null) {
         return null;
      }

      XExpression[] exps = getOperands(node);
      OperandInfo[] infos = new OperandInfo[exps.length];
      boolean changed = false;

      for(int i = 0; i < subqueries.length; i++) {
         OperandSubqueries operand = subqueries[i];

         if(operand == null) {
            continue;
         }

         boolean quantified = operand.isQuantified();
         OperandInfo info = infos[i] = new OperandInfo(operand.getOuterText());

         for(UniformSQL sub : operand.subs) {
            validateConditions0(query, sub, params, include, false, source);

            if(!removeUnset) {
               continue;
            }

            if(quantified) {
               if(validateConditions0(query, sub, params, include, true, source)) {
                  info.changed = true;
                  info.empty = info.empty || !hasCondition(sub);
               }
            }
            else if(isSingleRow(sub)) {
               info.changed = validateConditions0(query, sub, params, include, true, source) ||
                  info.changed;
            }
         }

         String text = operand.getText();

         if(!text.equals(operand.text)) {
            exps[i] = new XExpression(text, exps[i].getType());
            changed = true;
         }
      }

      XFilterNode copy = changed ? copyCondition(node, exps) : null;

      // the operands of the condition in the tree, a changed operand is in the copy
      if(copy != null || !changed) {
         for(int i = 0; i < infos.length; i++) {
            if(infos[i] != null) {
               operands.put(exps[i], infos[i]);
            }
         }
      }

      return copy;
   }

   /**
    * Check if a parameter without a value is in an operand of a condition. For an operand
    * with subqueries handled by rewriteOperandSubqueries, only the text outside the
    * subqueries is checked.
    */
   private static boolean isNullParam(XQuery query, String op, XExpression exp,
                                      VariableTable params, boolean include,
                                      Map<XExpression, OperandInfo> operands)
   {
      OperandInfo operand = exp == null ? null : operands.get(exp);

      return operand != null ? isNullParam(query, op, operand.outerText, params, include) :
         isNullParam(query, op, exp, params, include);
   }

   /**
    * Report the conditions without a value that rewriteOperandSubqueries removed from the
    * subqueries of the operands of a condition.
    */
   private static void checkOperandSubqueries(ChangedInfo info,
                                              Map<XExpression, OperandInfo> operands,
                                              XExpression... exps)
   {
      for(XExpression exp : exps) {
         OperandInfo operand = exp == null ? null : operands.get(exp);

         if(operand != null) {
            info.changed = info.changed || operand.changed;
            info.empty = info.empty || operand.empty;
         }
      }
   }

   /**
    * Get the subqueries of the expression operands of a binary or trinary condition.
    * @return the subqueries of each operand (null for an operand without one), or null if
    * no operand has a subquery to rewrite.
    */
   private static OperandSubqueries[] getOperandSubqueries(XQuery query, XFilterNode node,
                                                           VariableTable params,
                                                           boolean include,
                                                           JDBCDataSource source)
   {
      if(node instanceof XJoin) {
         return null;
      }

      String op = node instanceof XTrinaryCondition ? ((XTrinaryCondition) node).getOp() :
         node instanceof XBinaryCondition ? ((XBinaryCondition) node).getOp() : null;
      XExpression[] exps = getOperands(node);
      OperandSubqueries[] operands = new OperandSubqueries[exps.length];
      boolean found = false;

      for(int i = 0; i < exps.length; i++) {
         operands[i] = getOperandSubqueries(query, op, exps[i], params, include, source);
         found = found || operands[i] != null;
      }

      return found ? operands : null;
   }

   /**
    * Get the subqueries of the text of an expression operand that have a parameter with a
    * sentinel value or without a value.
    * @return the subqueries, or null if the operand has none, or if one of them can't be
    * parsed and generated as it is written, so the operand is left as it is.
    */
   private static OperandSubqueries getOperandSubqueries(XQuery query, String op,
                                                         XExpression exp,
                                                         VariableTable params,
                                                         boolean include,
                                                         JDBCDataSource source)
   {
      if(exp == null || !XExpression.EXPRESSION.equals(exp.getType()) ||
         !(exp.getValue() instanceof String))
      {
         return null;
      }

      String text = (String) exp.getValue();

      if(!text.contains("$(")) {
         return null;
      }

      OperandSubqueries operand = new OperandSubqueries(text);

      for(int[] span : findSubqueries(text)) {
         String subText = text.substring(span[0], span[1]);

         // nothing to rewrite or remove, the subquery isn't parsed
         if(!subText.contains("$(") || !hasSpecificParameter(subText, params) &&
            !isNullParam(query, op, subText, params, include))
         {
            continue;
         }

         // the same check as for a select list subquery: parsed, not lossy, and generated
         // to the same text
         UniformSQL sub = UniformSQL.parseSelectListSubquery(subText, source);

         if(sub == null) {
            LOG.debug("The subquery of the operand is left as it is: {}", text);
            return null;
         }

         operand.spans.add(span);
         operand.subs.add(sub);
      }

      return operand.spans.isEmpty() ? null : operand;
   }

   /**
    * Check if a parameter in the text has a sentinel value.
    */
   private static boolean hasSpecificParameter(String text, VariableTable params) {
      Matcher matcher = PARAMETER.matcher(text);

      while(matcher.find()) {
         if(getSpecificValue(params, matcher.group(1).trim()) != null) {
            return true;
         }
      }

      return false;
   }

   private static XExpression[] getOperands(XFilterNode node) {
      if(node instanceof XTrinaryCondition) {
         XTrinaryCondition tri = (XTrinaryCondition) node;
         return new XExpression[] { tri.getExpression1(), tri.getExpression2(),
                                    tri.getExpression3() };
      }
      else if(node instanceof XBinaryCondition) {
         XBinaryCondition bin = (XBinaryCondition) node;
         return new XExpression[] { bin.getExpression1(), bin.getExpression2() };
      }

      return new XExpression[0];
   }

   /**
    * Copy a condition with other operands. The condition and its operands are not changed,
    * they may be shared with the query that the validated query is a copy of.
    */
   private static XFilterNode copyCondition(XFilterNode node, XExpression[] exps) {
      XFilterNode copy = (XFilterNode) node.clone();

      if(copy instanceof XTrinaryCondition) {
         XTrinaryCondition tri = (XTrinaryCondition) copy;
         tri.setExpression1(exps[0]);
         tri.setExpression2(exps[1]);
         tri.setExpression3(exps[2]);
      }
      else if(copy instanceof XBinaryCondition) {
         XBinaryCondition bin = (XBinaryCondition) copy;
         bin.setExpression1(exps[0]);
         bin.setExpression2(exps[1]);
      }

      return copy;
   }

   /**
    * Find the subqueries, (select ...), in the text of an expression, e.g. the operand
    * 0 + (select ...) or ANY (select ...) of a condition, which the parser keeps as text.
    * String literals, quoted names and comments are skipped, so a parenthesis or a select in
    * them is not taken for sql. A subquery inside a found subquery is not returned, it is
    * part of the found one.
    * @param text the text of the expression.
    * @return the start (the open parenthesis) and the end (after the close parenthesis) of
    * each subquery, in order, or an empty list if there is none.
    */
   static List<int[]> findSubqueries(String text) {
      List<int[]> spans = new ArrayList<>();
      int len = text.length();

      for(int i = 0; i < len; i++) {
         int skip = skipQuotedOrComment(text, i);

         if(skip > i) {
            i = skip - 1;
         }
         else if(text.charAt(i) == '(' && isSelectAt(text, i + 1)) {
            int end = findCloseParen(text, i);

            if(end < 0) {
               break;
            }

            spans.add(new int[] { i, end });
            i = end - 1;
         }
      }

      return spans;
   }

   /**
    * Check if a subquery is guaranteed to return exactly one row: its select list is one
    * column that is exactly one aggregate call, count/sum/max/min/avg(...), and it has no
    * GROUP BY. The check is conservative. These are not single-row, though some of them
    * return one row: an aggregate in an expression (count(*) + 1, coalesce(max(x), 0),
    * max(x) - min(x)), and a subquery with HAVING (which may return no row). A window
    * aggregate, max(x) over (...), returns a row for each row and is not single-row.
    * @param sub the parsed subquery.
    */
   static boolean isSingleRow(UniformSQL sub) {
      XSelection selection = sub == null ? null : sub.getSelection();

      if(selection == null || selection.getColumnCount() != 1) {
         return false;
      }

      Object[] groupBy = sub.getGroupBy();

      if(sub.isGroupByAll() || groupBy != null && groupBy.length > 0 ||
         sub.getHaving() != null)
      {
         return false;
      }

      String column = selection.getColumn(0);

      if(column == null) {
         return false;
      }

      column = column.trim();
      Matcher matcher = AGGREGATE_CALL.matcher(column);

      // the parenthesis of the call closes the column, nothing (e.g. OVER (...)) follows it
      return matcher.lookingAt() &&
         findCloseParen(column, matcher.end() - 1) == column.length();
   }

   /**
    * Check if a select keyword is at the index, after optional white space.
    */
   private static boolean isSelectAt(String text, int index) {
      while(index < text.length() && Character.isWhitespace(text.charAt(index))) {
         index++;
      }

      int end = index + 6;
      return text.regionMatches(true, index, "select", 0, 6) &&
         (end >= text.length() || !Character.isLetterOrDigit(text.charAt(end)) &&
          text.charAt(end) != '_' && text.charAt(end) != '$');
   }

   /**
    * Find the parenthesis closing the one at the index, skipping the quoted text and the
    * comments.
    * @return the index after the close parenthesis, or -1 if it isn't closed.
    */
   private static int findCloseParen(String text, int open) {
      int depth = 0;

      for(int i = open; i < text.length(); i++) {
         int skip = skipQuotedOrComment(text, i);

         if(skip > i) {
            i = skip - 1;
            continue;
         }

         char c = text.charAt(i);

         if(c == '(') {
            depth++;
         }
         else if(c == ')' && --depth == 0) {
            return i + 1;
         }
      }

      return -1;
   }

   /**
    * Get the end of the string literal, quoted name or comment starting at the index.
    * @return the index after it (the text length if it isn't closed), or the index if none
    * starts there.
    */
   private static int skipQuotedOrComment(String text, int index) {
      char c = text.charAt(index);

      if(c == '\'' || c == '"' || c == '`') {
         int end = SQLQuoteScanner.skipQuoted(text, index, c, false);
         return end < 0 ? text.length() : end;
      }
      else if(c == '[') {
         // a [ that doesn't open a name (an array subscript) is an ordinary character
         int end = SQLQuoteScanner.skipQuoted(text, index, ']', false);
         return end < 0 ? index : end;
      }

      int end = SQLQuoteScanner.skipComment(text, index);
      return end < 0 ? index : end;
   }

   /**
    * The subqueries in the text of an expression operand of a condition.
    */
   private static final class OperandSubqueries {
      OperandSubqueries(String text) {
         this.text = text;
      }

      /**
       * Get the operand text with the generated text of each subquery in its place.
       */
      String getText() {
         StringBuilder sb = new StringBuilder(text);

         for(int i = spans.size() - 1; i >= 0; i--) {
            int[] span = spans.get(i);
            sb.replace(span[0], span[1], UniformSQL.getSelectListSubqueryText(subs.get(i)));
         }

         return sb.toString();
      }

      /**
       * Get the operand text without the subqueries, with the parameters outside them.
       */
      String getOuterText() {
         StringBuilder sb = new StringBuilder(text);

         for(int i = spans.size() - 1; i >= 0; i--) {
            int[] span = spans.get(i);
            sb.replace(span[0], span[1], "()");
         }

         return sb.toString();
      }

      /**
       * Check if the operand is a quantified subquery, ANY|SOME|ALL (select ...).
       */
      boolean isQuantified() {
         if(spans.size() != 1) {
            return false;
         }

         int start = 0;

         while(start < text.length() && Character.isWhitespace(text.charAt(start))) {
            start++;
         }

         Matcher matcher = QUANTIFIED_OPERAND.matcher(text).region(start, text.length());
         int[] span = spans.get(0);
         return matcher.lookingAt() && matcher.end() <= span[0] &&
            text.substring(matcher.end(), span[0]).isBlank() &&
            text.substring(span[1]).isBlank();
      }

      final String text;
      final List<int[]> spans = new ArrayList<>();
      final List<UniformSQL> subs = new ArrayList<>();
   }

   /**
    * An expression operand with subqueries, rewritten by rewriteOperandSubqueries.
    */
   private static final class OperandInfo {
      OperandInfo(String outerText) {
         this.outerText = outerText;
      }

      // the operand text without the subqueries
      final String outerText;
      // a condition without a value is removed from a subquery
      boolean changed;
      // a quantified subquery has no condition left, the condition is dropped as for IN
      boolean empty;
   }

   // a parameter, $(name) or $(@name)
   private static final Pattern PARAMETER = Pattern.compile("\\$\\(@?([^()]+)\\)");
   // an aggregate call at the start of a select list column
   private static final Pattern AGGREGATE_CALL =
      Pattern.compile("(count|sum|max|min|avg)\\s*\\(", Pattern.CASE_INSENSITIVE);

   /**
    * Create the condition replacing a condition whose parameter has a special value.
    * The parameter may be the right operand (a.id = $(p)), the only item of an IN list
    * (a.id IN ($(p))), the left operand of a comparison ($(p) = a.id), a BETWEEN bound or
    * the subject of a BETWEEN. The operand must be exactly the parameter, $(p) or the
    * string literal '$(p)'; an operand that only contains it, e.g. $(p) || 'x', is kept.
    * When both operands are parameters, the right one is checked first.
    * @return the new condition, or null if the condition doesn't use a special value.
    */
   private static XFilterNode createSpecificCondition(XFilterNode node, VariableTable params) {
      XFilterNode filterNode = node instanceof XTrinaryCondition ?
         createSpecificCondition((XTrinaryCondition) node, params) :
         createSpecificCondition((XBinaryCondition) node, params);

      if(filterNode != null) {
         filterNode.setName(node.getName());
      }

      return filterNode;
   }

   private static XFilterNode createSpecificCondition(XBinaryCondition bin,
                                                      VariableTable params)
   {
      String op = bin.getOp();
      String trimmedOp = op == null ? "" : op.trim();
      // <> and != carry their negation in the op, which is dropped by IS NULL,
      // e.g. "a.id <> $(p)" -> "not (a.id IS NULL)" and
      // "not (a.id <> $(p))" -> "a.id IS NULL"
      boolean opNot = "<>".equals(trimmedOp) || "!=".equals(trimmedOp);
      String value = bin.getExpression2().toString().trim();
      XBinaryCondition filterNode = null;

      Matcher matcher = SPECIFIC_RIGHT_OPERAND.matcher(value);

      // the right operand, e.g. a.id = $(p), or a.name LIKE $(p) ESCAPE '!', whose escape
      // character can't occur in '' or 'null'
      if(matcher.matches()) {
         String sentinel = getSpecificValue(params, getParameterName(matcher));

         if(XConstants.CONDITION_NULL_VALUE.equals(sentinel)) {
            filterNode = createIsNull(bin.getExpression1(), bin.isIsNot() != opNot);
         }
         else if(sentinel != null) {
            filterNode = new XBinaryCondition(bin.getExpression1(),
                                              getSpecificLiteral(sentinel), op);
            filterNode.setIsNot(bin.isIsNot());
         }
      }

      if(filterNode != null || bin instanceof XJoin) {
         return filterNode;
      }

      matcher = SPECIFIC_IN_LIST.matcher(value);

      // the only item of an IN list, e.g. a.id IN ($(p)). IN (NULL) is never true, so
      // NULL_VALUE means IS NULL, as for the ONE_OF condition
      if(matcher.matches()) {
         String sentinel = getSpecificValue(params, getParameterName(matcher));

         if(XConstants.CONDITION_NULL_VALUE.equals(sentinel)) {
            return createIsNull(bin.getExpression1(), bin.isIsNot() != opNot);
         }
         else if(sentinel != null) {
            XExpression list = new XExpression(
               "(" + getSpecificLiteral(sentinel).getValue() + ")", XExpression.EXPRESSION);
            filterNode = new XBinaryCondition(bin.getExpression1(), list, op);
            filterNode.setIsNot(bin.isIsNot());
            return filterNode;
         }
      }

      matcher = SPECIFIC_VARIABLE.matcher(bin.getExpression1().toString().trim());

      // the left operand, e.g. $(p) = a.id
      if(matcher.matches()) {
         String sentinel = getSpecificValue(params, getParameterName(matcher));

         // IS NULL on the right operand only means the same for a plain comparison, not
         // for $(p) IN (...), $(p) = ANY (select ...) or $(p) LIKE a.col ESCAPE '!'
         if(XConstants.CONDITION_NULL_VALUE.equals(sentinel)) {
            if(COMPARISON_OPS.contains(trimmedOp) &&
               !QUANTIFIED_OPERAND.matcher(value).lookingAt())
            {
               filterNode = createIsNull(bin.getExpression2(), bin.isIsNot() != opNot);
            }
         }
         // keep the operand order, < and > would have to be mirrored
         else if(sentinel != null) {
            filterNode = new XBinaryCondition(getSpecificLiteral(sentinel),
                                              bin.getExpression2(), op);
            filterNode.setIsNot(bin.isIsNot());
         }
      }

      if(filterNode == null) {
         warnKeptSentinels(bin, params);
      }

      return filterNode;
   }

   /**
    * Log a warning for a sentinel parameter that is kept as written in a condition, so that
    * its text (e.g. 'NULL_VALUE') is compared: an item of an IN list with other items, e.g.
    * a.name IN ($(p), 'x'), and an operand or IN list item that is exactly a parameter with
    * several values, one of them a sentinel. Rewriting them, e.g. to OR a.name IS NULL,
    * would return more rows (#78139), so they are only logged, as Condition logs a ONE_OF
    * condition with a sentinel among its values (Bug #78386). Nothing is logged unless an
    * item or value is a sentinel.
    */
   private static void warnKeptSentinels(XBinaryCondition bin, VariableTable params) {
      try {
         XExpression right = bin.getExpression2();
         String rightText = right == null ? "" : right.toString().trim();
         String leftText = bin.getExpression1() == null ? "" :
            bin.getExpression1().toString().trim();

         if(params == null || !rightText.contains("$(") && !leftText.contains("$(")) {
            return;
         }

         List<String> operands = new ArrayList<>();
         List<String> items = right == null || right.getValue() instanceof UniformSQL ?
            null : getListItems(rightText);

         if(items != null) {
            operands.addAll(items);
         }
         else if(right != null) {
            operands.add(rightText);
         }

         operands.add(leftText);

         Set<String> warned = new HashSet<>();

         for(int i = 0; i < operands.size(); i++) {
            String operand = operands.get(i);
            Matcher matcher = SPECIFIC_RIGHT_OPERAND.matcher(operand);

            if(!matcher.matches()) {
               continue;
            }

            String name = getParameterName(matcher);
            boolean listItem = items != null && i < items.size();
            String sentinel = listItem && items.size() > 1 ?
               getSpecificValue(params, name) : null;

            if(sentinel != null && warned.add(name)) {
               LOG.warn("The {} value of parameter {} is in an IN list with other items " +
                           "and is not rewritten, its text is compared: {}",
                        sentinel, name, bin);
               continue;
            }

            sentinel = getMultiValueSentinel(params, name);

            if(sentinel != null && warned.add(name)) {
               LOG.warn("Parameter {} has several values, one of them {}, which is not " +
                           "rewritten, its text is compared: {}", name, sentinel, bin);
            }
         }
      }
      catch(Exception ex) {
         LOG.debug("Failed to check the kept sentinel parameters of: {}", bin, ex);
      }
   }

   /**
    * Get the items of a parenthesized list, e.g. ($(p), 'x'), split at the commas outside
    * string literals and nested parentheses.
    * @return the trimmed items, or null if the text isn't one parenthesized list.
    */
   private static List<String> getListItems(String text) {
      if(text.length() < 2 || text.charAt(0) != '(' || text.charAt(text.length() - 1) != ')') {
         return null;
      }

      List<String> items = new ArrayList<>();
      boolean quoted = false;
      int depth = 0;
      int start = 1;

      for(int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);

         if(c == '\'') {
            quoted = !quoted;
         }
         else if(quoted) {
            continue;
         }
         else if(c == '(') {
            depth++;
         }
         else if(c == ')') {
            depth--;

            // the first parenthesis closes before the end, e.g. (a) + (b)
            if(depth == 0 && i != text.length() - 1) {
               return null;
            }
         }
         else if(c == ',' && depth == 1) {
            items.add(text.substring(start, i).trim());
            start = i + 1;
         }
      }

      if(quoted || depth != 0) {
         return null;
      }

      items.add(text.substring(start, text.length() - 1).trim());
      return items;
   }

   /**
    * Check if the sql refers to a parameter, as <tt>$(name)</tt> anywhere in the text, that
    * has several values, one of them a sentinel (NULL_VALUE, EMPTY_STRING or NULL_STRING).
    * Such a parameter is never rewritten, the check only tells whether a warning may be
    * logged for it (Bug #78386).
    */
   public static boolean hasMultiValueSentinelParameter(String sql, VariableTable params) {
      if(sql == null || params == null || !sql.contains("$(")) {
         return false;
      }

      Matcher matcher = SQL_PARAMETER.matcher(sql);

      while(matcher.find()) {
         if(getMultiValueSentinel(params, matcher.group(1)) != null) {
            return true;
         }
      }

      return false;
   }

   /**
    * Get the sentinel among the values of a parameter with several values. Unlike
    * getSpecificValue, which is what the rewrite uses, it only serves to log a warning.
    * @return the first sentinel value, or null if the parameter doesn't have several values
    * or none of them is a sentinel.
    */
   private static String getMultiValueSentinel(VariableTable params, String name) {
      try {
         Object val = params.get(name);

         if(val instanceof Object[] && ((Object[]) val).length > 1) {
            for(Object item : (Object[]) val) {
               if(Tool.equals(item, XConstants.CONDITION_NULL_VALUE) ||
                  Tool.equals(item, XConstants.CONDITION_EMPTY_STRING) ||
                  Tool.equals(item, XConstants.CONDITION_NULL_STRING))
               {
                  return (String) item;
               }
            }
         }
      }
      catch(Exception e) {
      }

      return null;
   }

   /**
    * Create the condition replacing a BETWEEN with a bound whose parameter has a special
    * value. A NULL_VALUE bound means IS NULL for the whole condition, as for the BETWEEN
    * condition, and the other bound is dropped with it. The other values replace the bound.
    * An EMPTY_STRING or NULL_STRING subject, e.g. $(p) BETWEEN a.low AND a.high, is
    * replaced too. A NULL_VALUE subject is kept, and so is the subject of the IS NULL a
    * NULL_VALUE bound creates.
    */
   private static XFilterNode createSpecificCondition(XTrinaryCondition tri,
                                                      VariableTable params)
   {
      String low = getSpecificValue(params, tri.getExpression2());
      String high = getSpecificValue(params, tri.getExpression3());
      String subject = getSpecificValue(params, tri.getExpression1());

      if(XConstants.CONDITION_NULL_VALUE.equals(subject)) {
         subject = null;
      }

      if(low == null && high == null && subject == null) {
         return null;
      }

      if(XConstants.CONDITION_NULL_VALUE.equals(low) ||
         XConstants.CONDITION_NULL_VALUE.equals(high))
      {
         return createIsNull(tri.getExpression1(), tri.isIsNot());
      }

      XTrinaryCondition filterNode = new XTrinaryCondition(
         subject == null ? tri.getExpression1() : getSpecificLiteral(subject),
         low == null ? tri.getExpression2() : getSpecificLiteral(low),
         high == null ? tri.getExpression3() : getSpecificLiteral(high), tri.getOp());
      filterNode.setIsNot(tri.isIsNot());
      return filterNode;
   }

   private static XBinaryCondition createIsNull(XExpression exp, boolean isNot) {
      XBinaryCondition filterNode =
         new XBinaryCondition(exp, new XExpression("IS NULL", XExpression.VALUE), "");
      filterNode.setIsNot(isNot);
      return filterNode;
   }

   private static XExpression getSpecificLiteral(String sentinel) {
      return new XExpression(XConstants.CONDITION_EMPTY_STRING.equals(sentinel) ? "''" :
                                "'null'", XExpression.VALUE);
   }

   /**
    * Get the special value of the parameter if the expression is exactly the parameter.
    */
   private static String getSpecificValue(VariableTable params, XExpression exp) {
      Matcher matcher = exp == null ? null :
         SPECIFIC_VARIABLE.matcher(exp.toString().trim());
      return matcher != null && matcher.matches() ?
         getSpecificValue(params, getParameterName(matcher)) : null;
   }

   /**
    * Get the parameter name matched by one of the operand patterns, from $(name) or from
    * the string literal '$(name)'.
    */
   private static String getParameterName(Matcher matcher) {
      return matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
   }

   /**
    * Get the special value of the parameter, NULL_VALUE, EMPTY_STRING or NULL_STRING.
    * A parameter with one value is the same as the value, as in Condition.
    * @return the special value, or null if the parameter doesn't have one.
    */
   private static String getSpecificValue(VariableTable params, String name) {
      try {
         Object val = params.get(name);

         if(val instanceof Object[] && ((Object[]) val).length == 1) {
            val = ((Object[]) val)[0];
         }

         if(Tool.equals(val, XConstants.CONDITION_NULL_VALUE) ||
            Tool.equals(val, XConstants.CONDITION_EMPTY_STRING) ||
            Tool.equals(val, XConstants.CONDITION_NULL_STRING))
         {
            return (String) val;
         }
      }
      catch(Exception e) {
      }

      return null;
   }

   // a parameter, $(name), or a string literal that is only a parameter, '$(name)' or
   // '$(@name)', whose value VarSQL puts between the quotes. An embedded $(@name) outside
   // quotes is sql text and is never matched.
   private static final String SPECIFIC_PARAMETER =
      "(?:\\$\\(([^()$@]+)\\)|'\\$\\(@?([^()$@']+)\\)')";
   // an operand that is exactly a parameter, and an IN list of only a parameter
   private static final Pattern SPECIFIC_VARIABLE = Pattern.compile(SPECIFIC_PARAMETER);
   private static final Pattern SPECIFIC_IN_LIST =
      Pattern.compile("\\(\\s*" + SPECIFIC_PARAMETER + "\\s*\\)");
   // the right operand, which the parser also gives the ESCAPE clause of a LIKE
   private static final Pattern SPECIFIC_RIGHT_OPERAND = Pattern.compile(
      SPECIFIC_PARAMETER + "(?:\\s+escape\\s+'(?:[^']|'')*')?", Pattern.CASE_INSENSITIVE);
   // the right operand of a quantified comparison, e.g. $(p) = ANY (select ...)
   private static final Pattern QUANTIFIED_OPERAND =
      Pattern.compile("(any|some|all)\\b", Pattern.CASE_INSENSITIVE);
   private static final Set<String> COMPARISON_OPS =
      Set.of("=", "<>", "!=", "<", ">", "<=", ">=");

   /**
    * Check if condition has param without value;
    * @param include, when set to true, will return true
    * even if the param was not defined in params, otherwise will
    * ony return true when a param was defined and set to null
    * in params.
    * @return true if no condition left.
    */
   public static ChangedInfo removeNoParamConditions(XQuery query, XFilterNode condition,
                                                     VariableTable params, boolean include) {
      return removeNoParamConditions(query, condition, params, include,
                                     Collections.emptyMap());
   }

   /**
    * Check if condition has param without value.
    * @param operands the operands with subqueries rewritten by rewriteOperandSubqueries.
    */
   private static ChangedInfo removeNoParamConditions(XQuery query, XFilterNode condition,
                                                      VariableTable params, boolean include,
                                                      Map<XExpression, OperandInfo> operands)
   {
      ChangedInfo info = new ChangedInfo();

      if(condition == null) {
         return info;
      }

      if(condition instanceof XSet) {
         XSet set = (XSet) condition;

         // x IS [NOT] TRUE/FALSE/UNKNOWN is not a junction, the truth value alone is not a
         // condition. Remove the whole truth test if its operand is removed (#77738). Check
         // before the loop, since a set with one child left is not a truth test
         if(SQLHelper.isTruthTest(set)) {
            ChangedInfo oinfo = removeNoParamConditions(query, (XFilterNode) set.getChild(0),
                                                        params, include, operands);

            if(oinfo.empty) {
               info.empty = true;
               info.changed = true;
            }
            else {
               info.changed = oinfo.changed;
            }

            return info;
         }

         for(int i = 0; i < set.getChildCount(); i++) {
            XFilterNode node = (XFilterNode) set.getChild(i);
            ChangedInfo sinfo = removeNoParamConditions(query, node, params, include,
                                                        operands);
            info.changed = sinfo.changed || info.changed;

            if(sinfo.empty) {
               set.removeChild(i);
               info.changed = true;
               i--;
            }
         }

         // if the parent set has only one child, move the single child of this
         // set to the parent so we don't have unnecessary set (parens) when
         // joins are removed
         if(set.getChildCount() == 1) {
            XSet parent = (XSet) set.getParent();

            if(parent != null) {
               // @by larryl, don't use getChildIndex() which uses equals() to
               // compare. By comparing instances we are assured it would not
               // find the wrong child.
               for(int i = 0; i < parent.getChildCount(); i++) {
                  if(parent.getChild(i) == set) {
                     final XNode child = set.getChild(0);
                     final String relation = set.getRelation();

                     // if the child is an XSet then only pull up if the merging rule is the same
                     if(!(child instanceof XSet) ||
                        Objects.equals(relation, ((XSet) child).getRelation()))
                     {
                        // keep the negation of this set on the child, not (y and <unset>)
                        // is not (y)
                        if(set.isIsNot()) {
                           ((XFilterNode) child).setIsNot(!((XFilterNode) child).isIsNot());
                        }

                        parent.setChild(i, child);
                        info.changed = true;
                        break;
                     }
                  }
               }
            }
         }
         else if(set.getChildCount() == 0) {
            info.empty = true;
            return info;
         }

         return info;
      }
      else if(condition instanceof XBinaryCondition) {
         XBinaryCondition bin = (XBinaryCondition) condition;
         String op = bin.getOp();

         if(isNullParam(query, op, bin.getExpression1(), params, include, operands) ||
            isNullParam(query, op, bin.getExpression2(), params, include, operands))
         {
            info.empty = !hasSubQueryCondition(bin);
            info.changed = true;
            return info;
         }

         checkOperandSubqueries(info, operands, bin.getExpression1(), bin.getExpression2());
      }
      else if(condition instanceof XUnaryCondition) {
         XUnaryCondition una = (XUnaryCondition) condition;
         String op = una.getOp();

         if(isNullParam(query, op, una.getExpression1(), params, include)) {
            info.empty = !hasSubQueryCondition(una);
            info.changed = true;
            return info;
         }
      }
      else if(condition instanceof XTrinaryCondition) {
         XTrinaryCondition tri = (XTrinaryCondition) condition;
         String op = tri.getOp();

         if(isNullParam(query, op, tri.getExpression1(), params, include, operands) ||
            isNullParam(query, op, tri.getExpression2(), params, include, operands) ||
            isNullParam(query, op, tri.getExpression3(), params, include, operands))
         {
            info.empty = !hasSubQueryCondition(tri);
            info.changed = true;
            return info;
         }

         checkOperandSubqueries(info, operands, tri.getExpression1(), tri.getExpression2(),
                                tri.getExpression3());
      }

      return info;
   }

   /**
    * Check if all params has value.
    * @param includeNotExisted, when set to true, will return true
    * even if the parm was not defined in params, otherwise will
    * ony return true when a parm was defined and set to null
    * in params.
    */
   private static boolean isNullParam(XQuery query, String op,
                                      XExpression exp, VariableTable params,
                                      boolean includeNotExisted) {
      Object val = exp.getValue();

      if(val instanceof UniformSQL) {
         return validateConditions(query, (UniformSQL) val, params, includeNotExisted);
      }
      else if(isNullParam(query, op, exp.toString(), params, includeNotExisted)) {
         return true;
      }

      return false;
   }

   private static boolean hasSubQueryCondition(XFilterNode node) {
      if(node instanceof XUnaryCondition) {
         XUnaryCondition cond = (XUnaryCondition) node;
         return hasSubQueryCondition(cond.getExpression1());
      }
      else if(node instanceof XBinaryCondition) {
         XBinaryCondition cond = (XBinaryCondition) node;
         return hasSubQueryCondition(cond.getExpression1()) ||
            hasSubQueryCondition(cond.getExpression2());
      }
      else if(node instanceof XTrinaryCondition) {
         XTrinaryCondition cond = (XTrinaryCondition) node;
         return hasSubQueryCondition(cond.getExpression1()) ||
            hasSubQueryCondition(cond.getExpression2()) ||
            hasSubQueryCondition(cond.getExpression3());
      }

      return false;
   }

   private static boolean hasSubQueryCondition(XExpression expression) {
      if(expression.getValue() instanceof UniformSQL) {
         return hasCondition((UniformSQL) expression.getValue());
      }

      return false;
   }

   private static boolean hasCondition(UniformSQL uniformSQL) {
      XFilterNode node = uniformSQL.getWhere();

      if(node != null && node.getChildCount() != 0) {
         return true;
      }

      for(int i = 0; i < uniformSQL.getTableCount(); i++) {
         SelectTable table = uniformSQL.getSelectTable(i);
         Object name = table.getName();

         if(name instanceof UniformSQL && hasCondition((UniformSQL) name)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if all params has value.
    * @param includeNotExisted, when set to true, will return true
    * even if the parm was not defined in params, otherwise will
    * ony return true when a parm was defined and set to null
    * in params.
    */
   private static boolean isNullParam(XQuery query, String op,
                                      String exp, VariableTable params,
                                      boolean includeNotExisted) {
      for(int i = 0; i < exp.length(); i++) {
         char ch = exp.charAt(i);
         char nch = (i < exp.length() - 1) ? exp.charAt(i + 1) : ' ';

         // escape
         if(ch == '\\') {
            i++;
            continue;
         }
         else if(ch == '$' && nch == '(') {
            int idx = exp.indexOf(')', i + 2);

            if(idx > 0) {
               String name = exp.substring(i + 2, idx).trim();

               // embed flag, stripped from name
               if(name.startsWith("@")) {
                  name = name.substring(1);
               }

               try {
                  // @by jasons, check if the parameter is query variable. If
                  // it is, don't remove it, it will be populated later.
                  XVariable var = query != null ? query.getVariable(name) :
                     null;

                  //if include not existed, always check val
                  //else only check val when contains name
                  boolean exists = includeNotExisted ? true :
                     params.contains(name);

                  Object val = params.get(name);

                  if(exists && (val == null || (val instanceof Object[] && ((Object[]) val).length == 0)) &&
                     !(var instanceof QueryVariable))
                  {
                     return true;
                  }

                  if(val instanceof UserVariable) {
                     UserVariable uvar = (UserVariable) val;
                     XValueNode vnode = uvar.getValueNode();

                     if(vnode == null || vnode.getValue() == null) {
                        return true;
                     }
                  }

                  // @by billh, for in, an empty array means null
                  if("in".equalsIgnoreCase(op)) {
                     if(val != null && val.getClass().isArray()) {
                        if(Array.getLength(val) == 0) {
                           return true;
                        }
                     }
                  }
               }
               catch(Exception e) {
                  return true;
               }

               i = idx;
               continue;
            }
         }
      }

      return false;
   }

   /**
    * Convert an object to SQL type.
    */
   public static Object toSQLValue(Object val, int sqltype) {
      if(val == null) {
         return null;
      }

      // @by larryl, make sure TIME type is passed as Time otherwise
      // DB2 will throw datetime value overflow
      if(val instanceof java.util.Date && sqltype == Types.TIME) {
         return new Time(((java.util.Date) val).getTime());
      }
      // java.sql.Date would not work for DateTime sql type
      else if(!(val.getClass().getName().startsWith("java.sql")) &&
          val instanceof java.util.Date) {
         return new java.sql.Timestamp(((java.util.Date) val).getTime());
      }
      else if(val instanceof XValueNode) {
         return ((XValueNode) val).toSQLValue();
      }
      else if(val instanceof XSequenceNode) {
         XSequenceNode snode = (XSequenceNode) val;
         Object ret = snode.getValue();

         if(ret != null) {
            return ret;
         }

         if(snode.getChildCount() == 1) {
            return snode.getChild(0).getValue();
         }

         Object[] arr = new Object[snode.getChildCount()];

         for(int i = 0; i < arr.length; i++) {
            arr[i] = snode.getChild(i).getValue();
         }

         return arr;
      }

      return val;
   }

   /**
    * Print an XML DOM node to the standard error stream.
    *
    * @param node the node to print.
    */
   public static void printDOMNode(Node node) {
      try {
         TransformerFactory factory = TransformerFactory.newInstance();

         try {
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
         }
         catch(IllegalArgumentException e) {
            LOG.debug("Transformer attribute {} not supported", XMLConstants.ACCESS_EXTERNAL_DTD);
         }

         try {
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
         }
         catch(IllegalArgumentException e) {
            LOG.debug(
               "Transformer attribute {} not supported", XMLConstants.ACCESS_EXTERNAL_STYLESHEET);
         }

         // debug pretty-printer of an in-memory DOM; external DTD/stylesheet access is cleared above.
         // nosemgrep: java.lang.security.audit.xxe.transformerfactory-dtds-not-disabled.transformerfactory-dtds-not-disabled
         Transformer transformer = factory.newTransformer();
         transformer.setOutputProperty(OutputKeys.INDENT, "yes");
         transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");

         DOMSource source = new DOMSource(node);
         StreamResult result = new StreamResult(System.err);

         transformer.transform(source, result);
      }
      catch(Exception e) {
         LOG.debug("Failed to print DOM node", e);
      }
   }

   /**
    * Print an xnode.
    */
   public static void printXNode(XNode node) {
      if(node == null) {
         System.err.print("null");
         return;
      }

      printXNode(node, 0, false);
   }

   /**
    * Print an xnode with the specified level.
    */
   public static void printXNode(XNode node, int level, boolean attr) {
      printXNode(node, level, attr, System.err);
   }

   public static void printXNode(XNode node, int level, boolean attr, PrintStream stream) {
      for(int i = 0; i < level; i++) {
         stream.print("\t");
      }

      if(attr) {
         stream.print("attribute: ");
      }

      Object nval = node.getValue();

      if(node instanceof XFilterNode) {
         nval = node.toString();
      }

      String cls = node.getClass().getName();
      int index = cls.lastIndexOf('.');

      if(index >= 0) {
         cls = cls.substring(index + 1);
      }

      stream.print(node.getName() + "{" + cls + '@' + node.addr() + "}(" +
         (nval == null ? "" : nval.toString()) + ")[");
      Enumeration<String> attrs = node.getAttributeNames();
      boolean first = true;

      while(attrs.hasMoreElements()) {
         if(first) {
            first = false;
         }
         else {
            stream.print(", ");
         }

         String key = attrs.nextElement();
         Object val = node.getAttribute(key);
         stream.print(key + ": " + val);
      }

      stream.println("]");

      if(!attr && (node instanceof XTypeNode)) {
         XTypeNode tnode = (XTypeNode) node;

         for(int i = 0; i < tnode.getAttributeCount(); i++) {
            printXNode(tnode.getAttribute(i), level + 1, true, stream);
         }
      }

      if(!attr) {
         for(int i = 0; i < node.getChildCount(); i++) {
            printXNode(node.getChild(i), level + 1, false, stream);
         }
      }
   }

   /**
    * Get the identity finder.
    * @return the identity finder.
    */
   public static XIdentityFinder getXIdentityFinder() {
      IDENTITY_LOCK.lock();

      try {
         XIdentityFinder finder = ConfigurationContext.getContext().get(IDENTITY_KEY);

         if(finder == null) {
            finder = new XIdentityFinder() {
               @Override
               public IdentityID[] getUserRoles(Principal user) {
                  if(user instanceof XPrincipal) {
                     return ((XPrincipal) user).getRoles();
                  }

                  return new IdentityID[0];
               }

               @Override
               public String[] getUserGroups(Principal user) {
                  if(user instanceof XPrincipal) {
                     return ((XPrincipal) user).getGroups();
                  }

                  return new String[0];
               }

               @Override
               public String getUserOrganizationId(Principal user) {
                  if(user instanceof XPrincipal) {
                     return ((XPrincipal) user).getOrgId();
                  }

                  return null;
               }

               @Override
               public IdentityID[] getUsers() {
                  return new IdentityID[] {new IdentityID("anonymous", Organization.getDefaultOrganizationID())};
               }

               @Override
               public XPrincipal create(Identity id) {
                  return new XPrincipal(
                     id.getIdentityID(), new IdentityID[0], new String[0], id.getOrganizationID());
               }

               @Override
               public boolean isSecurityExisting() {
                  return false;
               }
            };

            ConfigurationContext.getContext().put(IDENTITY_KEY, finder);
         }

         return finder;
      }
      finally {
         IDENTITY_LOCK.unlock();
      }
   }

   /**
    * Get the identity finder.
    * @param finder the identity finder.
    */
   public static void setXIdentityFinder(XIdentityFinder finder) {
      // a script can reach this static, and a null finder would reset every
      // user's role, group and org resolution on the node (Bug #77348)
      if(finder == null && JavaScriptEngine.isScriptThread()) {
         throw new java.lang.SecurityException("The identity finder cannot be removed by a script");
      }

      IDENTITY_LOCK.lock();

      try {
         if(finder == null) {
            ConfigurationContext.getContext().remove(IDENTITY_KEY);
         }
         else {
            ConfigurationContext.getContext().put(IDENTITY_KEY, finder);
         }
      }
      finally {
         IDENTITY_LOCK.unlock();
      }
   }

   /**
    * Check if contains format.
    * @return true if contains format.
    */
   public static boolean containsFormat(Map mmap) {
      if(mmap == null) {
         return false;
      }

      Collection vals = mmap.values();
      Iterator it = vals.iterator();

      while(it.hasNext()) {
         Object obj = it.next();

         if(Tool.NULL == obj) {
            continue;
         }

         XMetaInfo info = (XMetaInfo) obj;
         XFormatInfo format = info != null ? info.getXFormatInfo() : null;

         if(format != null && !format.isEmpty()) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if contains drill.
    * @return true if contains drill.
    */
   public static boolean containsDrill(Map mmap) {
      if(mmap == null) {
         return false;
      }

      Collection vals = mmap.values();
      Iterator it = vals.iterator();

      while(it.hasNext()) {
         Object obj = it.next();

         if(Tool.NULL == obj) {
            continue;
         }

         XMetaInfo info = (XMetaInfo) obj;
         XDrillInfo drill = info != null ? info.getXDrillInfo() : null;

         if(drill != null && !drill.isEmpty()) {
            return true;
         }
      }

      return false;
   }

   /**
    * Copy the user database credentials from user to the variable table.
    */
   public static void copyDBCredentials(XPrincipal user, VariableTable vtable) {
      if(user == null) {
         return;
      }

      for(String pname : user.getPropertyNames()) {
         if(pname.startsWith("_Db_")) {
            vtable.put(pname, user.getProperty(pname));
         }
      }
   }

   /**
    * Get the tables of a sql string.
    *
    * @return the tables of a sql string.
    */
   public static String[] getTablesForSQLString(String sql, final int stype) {
      final List list = new ArrayList();
      SQLIterator iterator = new SQLIterator(sql);
      SQLIterator.SQLListener listener = (type, value, comment) -> {
         if(type == stype) {
            list.add(value);
         }
      };

      iterator.addSQLListener(listener);
      iterator.iterate();
      String[] arr = new String[list.size()];
      list.toArray(arr);

      return arr;
   }

   /**
    * Format an object with the specified format.
    *
    * @param format     the format.
    * @param val        the value that is to be formated use the format.
    * @param ignoreDate do not format if the format is DateFormat and the value
    *                   is not date type.
    */
   public static String format(Format format, Object val, boolean ignoreDate) {
      // support date-part passed in as number, see ExtendedDateFormat.format()
      if(format instanceof ExtendedDateFormat && val instanceof Number) {
         double dval = ((Number) val).doubleValue();

         if(dval > -12 && dval < 1000 && Math.ceil(dval) == Math.floor(dval)) {
            return format.format(new Date((long) dval));
         }
      }

      // do not special check date, so part level of date will also format
      // correct, for the case user set format to a number such as set to
      // customer_id, we also format it
      // if the val is from a measure ref, don't apply the date format to it
      if(ignoreDate) {
         ignoreDate = format instanceof DateFormat && !(val instanceof Date);
      }

      if(val == null || ignoreDate) {
         return val == null ? "" : Tool.toString(val);
      }

      if(format == null) {
         if(val instanceof Time) {
            return Tool.getTimeFormat().format(val);
         }
         else if(val instanceof java.sql.Date) {
            return Tool.getDateFormat().format(val);
         }
         else if(val instanceof Date) {
            return Tool.getDateTimeFormat().format(val);
         }

         return Tool.toString(val);
      }

      if(format instanceof java.text.MessageFormat ||
         format instanceof MessageFormat)
      {
         Object[] arr = val instanceof Object[] ?
            (Object[]) val : (val == null ? new Object[0] : new Object[]{ val });
         return format.format(arr);
      }

      if((format instanceof NumberFormat) && val != null &&
         !(val instanceof Number))
      {
         try {
            return format.format(Double.valueOf(val.toString()));
         }
         catch(Exception ex) {
            // if failed, just return a string to avoid exception
            return Tool.toString(val);
         }
      }

      if((format instanceof NumberFormat) && (val instanceof Number)) {
         try {
            return format.format(Double.valueOf(val.toString()));
         }
         catch(Exception ex) {
            // if failed, just return a string to avoid exception
            return Tool.toString(val);
         }
      }

      // if format is not support, return original value to ignore exception
      try {
         return format.format(val);
      }
      catch(Exception ex) {
         return Tool.toString(val);
      }
   }

   /**
    * Get the columns of a logical model.
    *
    * @param lmodel    the specified logical model.
    * @param partition the specified partition.
    *
    * @return the physical columns of a logical model.
    */
   public static String[] getColumns(XLogicalModel lmodel, XPartition partition) {
      // @by stephenwebster, make key into cache unique for extended partitions.
      String partitionName = partition.getBasePartition() != null ?
         partition.getBasePartition().getName() + "^^" + partition.getName() :
         partition.getName();
      XPartition tempPartition = partitionDataCache().get(partitionName);

      if(tempPartition == null) {
         tempPartition = partition.applyAutoAliases();
         partitionDataCache().put(partitionName, tempPartition);
      }

      partition = tempPartition;

      Set set = new HashSet();
      Enumeration entities = lmodel.getEntities();

      while(entities.hasMoreElements()) {
         XEntity entity = (XEntity) entities.nextElement();
         Enumeration attributes = entity.getAttributes();

         while(attributes.hasMoreElements()) {
            XAttribute attribute = (XAttribute) attributes.nextElement();
            String[] columns = getPhysicalColumns(partition, attribute);

            for(int i = 0; i < columns.length; i++) {
               set.add(columns[i]);
            }
         }
      }

      String[] columns = new String[set.size()];
      set.toArray(columns);

      return columns;
   }

   /**
    * Change info.
    */
   private static final class ChangedInfo {
      public boolean changed;
      public boolean empty;
   }

   /**
    * Convert the Condition(Variable/Expression) when op is DateIn
    * to sql mergeable condition.
    */
   public static Condition convertVariableCondition(XCondition xcond,
      VariableTable vars, boolean isTimestamp)
    {
      if(!(xcond instanceof Condition)) {
         return null;
      }

      Condition cond = (Condition) xcond;

      for(int i = 0; i < cond.getValueCount(); i++) {
         Object val = cond.getValue(i);

         if(val instanceof UserVariable) {
            UserVariable var = (UserVariable) val;
            String name = var.getName();

            if(name == null || name.length() == 0) {
               return null;
            }

            Object userv = null;

            try {
               userv = vars.get(name);

               if(userv == null) {
                  return null;
               }

               cond = cond.toSqlCondition(isTimestamp, userv.toString());
            }
            catch(Exception ex) {
               LOG.error("Failed to set value of user variable "
                  + name + " to " + userv, ex);
            }
         }
         else if(val instanceof ExpressionValue){
            ExpressionValue eval = (ExpressionValue) val;
            String exp = eval.getExpression().replaceAll("\"", "");

            if(exp == null || exp.length() == 0) {
               return null;
            }

            cond = cond.toSqlCondition(isTimestamp, exp);
         }
         else {
            cond = cond.toSqlCondition(isTimestamp, val.toString());
         }

         if(cond == null) {
            return null;
         }

         return cond;
      }

      return null;
   }

   public static void convertDateCondition(ConditionList conds,
       VariableTable vars)
   {
      convertDateCondition(conds, vars, false);
   }

   /**
    * Convert the DateCondition to sql mergeable condition.
    * @param isMV is used in mv execution.
    */
   public static void convertDateCondition(ConditionList conds,
      VariableTable vars, boolean isMV)
   {
      for(int i = 0; i < conds.getConditionSize(); i++) {
         ConditionItem item = conds.getConditionItem(i);

         if(item == null) {
            continue;
         }

         boolean isTimestamp = XSchema.TIME_INSTANT.equals(item.getAttribute().getDataType());
         XCondition xcond = item.getXCondition();
         Condition cond = null;

         if(!(xcond instanceof DateCondition) || (xcond instanceof DateRange)) {
            if(xcond.getOperation() == XCondition.DATE_IN) {
               cond = convertVariableCondition(xcond, vars, isTimestamp);
            }
            else {
               continue;
            }
         }
         else {
            cond = ((DateCondition) xcond).toSqlCondition(isTimestamp);
         }

         if(cond == null) {
            return;
         }

         cond.setType(xcond.getType());
         item.setXCondition(cond);
         conds.setItem(i, item);

         if(isMV) {
            convertDateRange(cond, isTimestamp);
         }
      }
   }

   /**
    * Convert the DateCondition to sql mergeable condition.
    */
   private static void convertDateRange(Condition cond, boolean isTimestamp) {
      if(cond.getOperation() != Condition.BETWEEN) {
         return;
      }

      Object obj0 = cond.getValue(0);
      Object obj1 = cond.getValue(1);

      if(!(obj0 instanceof java.util.Date) && !(obj1 instanceof java.util.Date)) {
         return;
      }
      else if(isTimestamp && obj0 instanceof java.sql.Timestamp) {
         return;
      }

      Calendar calendar = CoreTool.calendar.get();
      calendar.setTime((java.util.Date) obj0);
      calendar.set(Calendar.HOUR_OF_DAY, 0);
      calendar.set(Calendar.MINUTE, 0);
      calendar.set(Calendar.SECOND, 0);
      calendar.set(Calendar.MILLISECOND, 0);

      java.sql.Timestamp time1 = new java.sql.Timestamp(calendar.getTimeInMillis());

      calendar.setTime((java.util.Date) obj1);
      calendar.set(Calendar.HOUR_OF_DAY, 23);
      calendar.set(Calendar.MINUTE, 59);
      calendar.set(Calendar.SECOND, 59);
      calendar.set(Calendar.MILLISECOND, 999);

      java.sql.Timestamp time2 = new java.sql.Timestamp(calendar.getTimeInMillis());

      cond.setValue(0, time1);
      cond.setValue(1, time2);
   }

   /**
    * Create a replet command string for a hyperlink. At runtime, if this method
    * is called, inetsoft.sree must be loaded into jvm, for its a sree function.
    */
   public static String getCommand(Hyperlink.Ref link, String servlet) {
      try {
         Class[] params = new Class[] {Hyperlink.Ref.class, String.class};
         Object[] args = new Object[] {link, servlet};
         return (String) Tool.call(null, "inetsoft.sree.internal.SUtil",
                              "getCommand", params, args);
      }
      catch(Exception ex) {
         LOG.error(
                     "Failed to get Javascript for command: " + link, ex);
         throw new RuntimeException(ex);
      }
   }

   /**
    * Create join for tables which are from partition but not in query.
    */
   public static void applyPartition(UniformSQL sql, XPartition partition,
      Set tableset, Set originating, Set others)
   {
      if(partition == null) {
         return;
      }

      XRelationship[] rels = partition.findRelationships(originating, others);
      XJoin[] joins = sql.getJoins();

      for(int i = 0; i < rels.length; i++) {
         String leftTable = rels[i].getDependentTable();
         String rightTable = rels[i].getIndependentTable();

         // intermediate joins may have already been created
         for(int l = 0; joins != null && l < joins.length; l++) {
            if((leftTable.equals(joins[l].getTable1(sql)) &&
               rightTable.equals(joins[l].getTable2(sql))) ||
               (leftTable.equals(joins[l].getTable2(sql)) &&
               rightTable.equals(joins[l].getTable1(sql))))
            {
               continue;
            }
         }

         if(!tableset.contains(leftTable)) {
            Object leftalias = partition.getRunTimeTable(leftTable, true);

            if(leftalias != null) {
               sql.addTable(leftTable, leftalias);
            }
            else {
               sql.addTable(leftTable);
            }

            tableset.add(leftTable);
         }

         if(!tableset.contains(rightTable)) {
            Object rightalias = partition.getRunTimeTable(rightTable, true);

            if(rightalias != null) {
               sql.addTable(rightTable, rightalias);
            }
            else {
               sql.addTable(rightTable);
            }

            tableset.add(rightTable);
         }

         XJoin join = new XJoin(
            new XExpression(rels[i].getDependentTable() +
                            "." + rels[i].getDependentColumn(),
                            XExpression.FIELD),
            new XExpression(rels[i].getIndependentTable() + "." +
                            rels[i].getIndependentColumn(),
                            XExpression.FIELD),
            rels[i].getJoinType());

         sql.addJoin(join, rels[i].getMerging());
      }
   }

   /**
    * Execute a query.
    * @param name query name.
    * @param val query parameters as an array of pairs. Each pair is an
    * array of name and value.
    */
   public static Object runQuery(String name, Object val, Principal user, VariableTable vars) {
      return runQuery(name, val, user, vars, true);
   }

   /**
    * Execute a query.
    * @param name query name.
    * @param val query parameters as an array of pairs. Each pair is an
    * array of name and value.
    */
   public static Object runQuery(String name, Object val, Principal user,
                                 VariableTable vars, boolean disableVPM)
   {
      return runQuery(name, val, user, vars, disableVPM, false);
   }

   public static Object runQuery(String name, Object val, Principal user,
                                 VariableTable vars, boolean disableVPM,
                                 boolean reportScript)
   {
      if(vars == null) {
         vars = new VariableTable();
      }
      else {
         // run query should not affect the original variable table.
         vars = vars.clone();
      }

      // log execution
      QueryRecord queryRecord = null;
      AssetEntry observedEntry = null;
      boolean observed = false;

      try {
         // BC, same as 11.1 XUtil.runQuery and ReportJavaScriptEngine.runQuery
         vars = JSObject.convertToVariableTable(val, vars, reportScript);

         String userSessionID = user instanceof XPrincipal
            ? ((XPrincipal) user).getSessionID()
            : XSessionService.getService().createSessionID(XSessionService.USER, null);
         String execType = QueryRecord.EXEC_TYPE_START;
         Timestamp execTimestamp = new Timestamp(System.currentTimeMillis());
         queryRecord = new QueryRecord(
            null, userSessionID, null, null, execType, execTimestamp,
            QueryRecord.EXEC_STATUS_SUCCESS, null);

         XTable table;
         String message = null;

         // check for worksheet e.g. ws:global:f1/worksheet1
         if(name.startsWith("ws:")) {
            AssetEntry entry = AssetEntry.createAssetEntry(name, ((XPrincipal) user).getOrgId());
            observedEntry = entry;
            boolean noPermission = SreeEnv.getProperty("security.provider").equals("") &&
               !VpmProcessor.useVpmSecurity();

            // Bug #77522: a user-scope (private) worksheet may only be run by its owner or a site
            // admin. The ASSET path walk below is scope-blind (it checks the global worksheet ACL
            // of the same path), and ReportWorksheetProcessor loads the sheet without a permission
            // check, so ask the real asset engine with checkUserAsset=true. This also applies to
            // report scripts, since the b.c. exemption below was never meant to expose another
            // user's private worksheet.
            if(!noPermission && entry.getScope() == AssetRepository.USER_SCOPE) {
               try {
                  AssetUtil.getAssetRepository(false).checkAssetPermission(
                     user, entry, ResourceAction.READ, true);
               }
               catch(Exception ex) {
                  LOG.debug("Permission denied to run user worksheet: {}", entry, ex);
                  message = Catalog.getCatalog().getString(
                     "em.common.security.no.permission", entry.getPath());
               }

               if(message != null) {
                  throw new ScriptException(message);
               }
            }
            // @by jasonshobe, fix bug1400096326732: don't check permissions if
            // being invoked from report (preserve b.c. after bug1368179287358)
            else if(!reportScript) {
               if(!noPermission && entry.getScope() != AssetRepository.REPORT_SCOPE) {
                  try {
                     AssetEntry parent = entry;

                     // check worksheet and its folder permission
                     while(user != null && !parent.isRoot()) {
                        if(!SecurityEngine.getSecurity().checkPermission(
                           user, ResourceType.ASSET, parent.getPath(), ResourceAction.READ))
                        {
                           message = Catalog.getCatalog().getString(
                              "em.common.security.no.permission",
                              entry.getPath());
                        }

                        parent = parent.getParent();
                     }
                  }
                  catch(Exception ex) {
                     LOG.error(
                        "Failed to check asset permission: " + entry, ex);
                     notifyRunQueryObserver(entry, RunQueryOutcome.ERROR);
                     observed = true;
                     return null;
                  }

                  if(message != null) {
                     notifyRunQueryObserver(entry, RunQueryOutcome.DENIED);
                     observed = true;
                     throw new ScriptException(message);
                  }
               }
            }

            if(queryRecord != null) {
               String execSessionID = XSessionService.getService().createSessionID(
                  XSessionService.WORKSHEET, entry.getPath());
               queryRecord.setExecSessionID(execSessionID);
               queryRecord.setObjectName(entry.getPath());
               queryRecord.setObjectType(QueryRecord.OBJECT_TYPE_WORKSHEET);
               Audit.getInstance().auditQuery(queryRecord, user);
               queryRecord.setExecType(QueryRecord.EXEC_TYPE_FINISH);
            }

            ReportWorksheetProcessor proc = new ReportWorksheetProcessor();

            table = proc.execute(entry, vars, user);
            notifyRunQueryObserver(
               entry, table == null ? RunQueryOutcome.NOT_FOUND : RunQueryOutcome.FOUND);
            observed = true;

            if(queryRecord != null) {
               queryRecord.setExecTimestamp(new Timestamp(System.currentTimeMillis()));
               queryRecord.setExecStatus(QueryRecord.EXEC_STATUS_SUCCESS);
            }
         }
         else {
            return null;
         }

         return new XTableArray(table);
      }
      catch(Throwable ex) {
         if(queryRecord != null) {
            queryRecord.setExecType(QueryRecord.EXEC_TYPE_FINISH);
            queryRecord.setExecTimestamp(new Timestamp(System.currentTimeMillis()));
            queryRecord.setExecStatus(QueryRecord.EXEC_STATUS_FAILURE);
            queryRecord.setExecError(ex.getMessage());
         }

         if(!observed) {
            notifyRunQueryObserver(observedEntry, RunQueryOutcome.ERROR);
         }

         LOG.error("Failed to run query: " + name, ex);

         if(ex instanceof ScriptException) {
            // vs
            if(!reportScript) {
               CoreTool.addUserWarning(ex.getMessage());
            }
            // adhoc
            else {
               throw (ScriptException) ex;
            }
         }
      }
      finally {
         if(queryRecord != null) {
            Audit.getInstance().auditQuery(queryRecord, user);
         }
      }

      return null;
   }

   /**
    * Outcome of a {@code ws:} {@link #runQuery} call, as reported to the thread's
    * {@link #setRunQueryObserver observer}.
    */
   public enum RunQueryOutcome {
      /** The worksheet was resolved and executed. */
      FOUND,
      /** The worksheet run returned no table (absent entry, or an existing worksheet with no data). */
      NOT_FOUND,
      /** The caller failed the READ permission check. */
      DENIED,
      /** Resolution or execution failed for another reason. */
      ERROR
   }

   /**
    * Install an opt-in observer for the {@code ws:} runQuery calls made on the current thread.
    * Unset by default, so Viewer/Composer/Schedule behavior is unchanged.
    *
    * @return the previously installed observer (or null), to be passed back to
    *         {@link #restoreRunQueryObserver} in a finally block.
    */
   public static BiConsumer<AssetEntry, RunQueryOutcome> setRunQueryObserver(
      BiConsumer<AssetEntry, RunQueryOutcome> observer)
   {
      BiConsumer<AssetEntry, RunQueryOutcome> previous = RUN_QUERY_OBSERVER.get();
      RUN_QUERY_OBSERVER.set(observer);
      return previous;
   }

   /**
    * Restore the observer returned by {@link #setRunQueryObserver}.
    */
   public static void restoreRunQueryObserver(BiConsumer<AssetEntry, RunQueryOutcome> previous) {
      if(previous == null) {
         RUN_QUERY_OBSERVER.remove();
      }
      else {
         RUN_QUERY_OBSERVER.set(previous);
      }
   }

   private static void notifyRunQueryObserver(AssetEntry entry, RunQueryOutcome outcome) {
      BiConsumer<AssetEntry, RunQueryOutcome> observer = RUN_QUERY_OBSERVER.get();

      if(observer == null || entry == null) {
         return;
      }

      try {
         observer.accept(entry, outcome);
      }
      catch(Throwable ex) {
         // an observer fault must never change runQuery's result
         LOG.debug("runQuery observer failed", ex);
      }
   }

   /**
    * Get the default format for the date range.
    */
   public static SimpleDateFormat getDefaultDateFormat(int daterange) {
      return getDefaultDateFormat(daterange, XSchema.TIME_INSTANT);
   }

   /**
    * Get the default format for the date range.
    */
   public static SimpleDateFormat getDefaultDateFormat(int daterange, String dtype) {
      if(!XSchema.isDateType(dtype) && !XSchema.isNumericType(dtype) && dtype != null) {
         return null;
      }

      if(daterange < 0) {
         return null;
      }

      String[] patterns = DEFAULT_PATTERN.get(daterange);

      if(patterns == null) {
         return null;
      }

      Locale local = Catalog.getCatalog().getLocale();
      local = local == null ? Locale.getDefault() : local;
      SimpleDateFormat[] fmts = new SimpleDateFormat[patterns.length];

      for(int i = 0;  i < patterns.length; i++) {
         fmts[i] = new ExtendedDateFormat(patterns[i], local);
      }

      return XSchema.TIME.equals(dtype) && fmts.length > 1? fmts[1] : fmts[0];
   }

   /**
    * Add table into SQLDefinition.
    */
   public static void addTable(UniformSQL sql, XPartition partition, String tbl) {
      Object alias = partition.getRunTimeTable(tbl, true);
      SelectTable stable = alias == null?
         sql.addTable(tbl, tbl, null, null, false) :
         sql.addTable(tbl, alias, null, null, false);
      XPartition.PartitionTable ptable = partition.getPartitionTable(tbl);

      if(ptable != null) {
         stable.setCatalog(ptable.getCatalog());
         stable.setSchema(ptable.getSchema());
      }
   }

   /**
    * Check the script if is all comment.
    * @param script the script.
    * @return if is all comment.
    */
   public static boolean isAllComment(String script) {
      String [] lines = script.split("\n");
      boolean multiLine = false;

      for(int i = 0; i < lines.length; i++) {
         String line = lines[i].trim();

         if(multiLine) {
            multiLine = !line.endsWith("*/");
            continue;
         }
         else if(line.startsWith("/*")) {
            multiLine = true;
            continue;
         }
         else if(line.startsWith("//")) {
            continue;
         }

         return false;
      }

      return true;
   }

   /**
    * Format a date variable value with the date format registered for the variable.
    *
    * @param obj      the value.
    * @param format   the registered format, or null.
    * @param fallback the text used when the value is not a date, there is no format or the
    *                 format can not be applied.
    */
   private static String formatVariableValue(Object obj, String format, String fallback) {
      if(format == null || !(obj instanceof Date)) {
         return fallback;
      }

      try {
         DateTimeFormatter formatter = DateTimeFormatter.ofPattern(format);
         long time = ((Date) obj).getTime();

         try {
            // java.sql.Date.toLocalDate() reads the date as SimpleDateFormat
            // does, java.time would shift dates before 1901 (bug #77450)
            return new java.sql.Date(time).toLocalDate().format(formatter);
         }
         catch(java.time.temporal.UnsupportedTemporalTypeException ex) {
            // the pattern has time fields (bug #81117)
            return new java.sql.Timestamp(time).toLocalDateTime().format(formatter);
         }
      }
      catch(Exception e) {
         return fallback;
      }
   }

   /**
    * Replace variable in a string with its value.
    */
   public static String replaceVariable(String str, VariableTable vars) {
      return replaceVariable(str, vars, false);
   }

   public static String replaceVariable(String str, VariableTable vars, boolean doEncode) {
      if(str != null) {
         int st;
         int ed;
         int idx = 0;

         while(true) {
            st = str.indexOf("$(", idx);
            ed = str.indexOf(')', st);

            if(st >= 0 && ed > st + 2) {
               String varName = str.substring(st + 2, ed);
               String varValue = null;

               try {
                  Object obj = vars.get(varName);

                  if(obj != null) {
                     if(obj.getClass().isArray()) {
                        int len = Array.getLength(obj);

                        for(int i = 0; i < len; i++) {
                           Object element = Array.get(obj, i);
                           String s = formatVariableValue(
                              element, vars.getFormat(varName), Tool.toString(element));

                           if(doEncode) {
                              s = Tool.encodeURL(s);
                           }

                           varValue = varValue == null ? s : varValue + "," + s;
                        }
                     }
                     else {
                        varValue = formatVariableValue(obj, vars.getFormat(varName), obj.toString());

                        if(doEncode) {
                           varValue = Tool.encodeURL(varValue);
                        }
                     }
                  }
               }
               catch(Exception e) {
               }

               if(varValue != null) {
                  str = str.substring(0, st) + varValue + str.substring(ed + 1);
                  idx = st + varValue.length();
               }
               else {
                  idx = ed;
               }
            }
            else {
               break;
            }
         }
      }

      return str;
   }

   /**
    * Replace with environment variable.
    */
   public static String replaceEnvVariable(String str) {
      if(str == null) {
         return str;
      }

      int idx0 = -1;
      int idx1 = -1;

      while(true) {
         idx0 = str.indexOf("$(", idx0);

         if(idx0 != -1) {
            idx1 = str.indexOf(')', idx0);

            if(idx1 != -1) {
               String var = str.substring(idx0 + 2, idx1);
               String val = SreeEnv.getProperty(var);
               val = val == null ? System.getProperty(var) : val;

               if(val != null) {
                  str = str.substring(0, idx0) + val + str.substring(idx1 + 1);
               }
               else {
                  idx0 = idx1;
               }
            }
            else {
               break;
            }
         }
         else {
            break;
         }
      }

      return str;
   }

   /**
    * Get logic model.
    */
   public static XLogicalModel getLogicModel(XSourceInfo sinfo, Principal user) {
      if(sinfo == null || sinfo.getType() != XSourceInfo.MODEL) {
         return null;
      }

      DataSourceRegistry reg = DataSourceRegistry.getRegistry();
      String dname = sinfo.getPrefix();
      XDataSource ds = reg.getDataSource(dname);
      XDataModel model = ds == null ? null : reg.getDataModel(ds.getFullName());
      return model == null ? null : model.getLogicalModel(sinfo.getSource(),
         user);
   }

   /**
    * Gets the items to be added to a hierarchy list for the specified
    * condition node.
    *
    * @param condition     the condition to add.
    *
    * @return the list of items to be appended to the hierarchy list.
    */
   public static List<HierarchyItem> constructConditionList(XFilterNode condition)
   {
      List<HierarchyItem> target = new ArrayList<>();
      constructConditionList(target, condition, 0);
      return target;
   }

   /**
    * Gets the items to be added to a hierarchy list for the specified
    * condition node.
    *
    * @param target        the list of hierarchy items to be appended.
    * @param condition     the condition to add.
    * @param level         the grouping level of the condition.
    */
   private static void constructConditionList(List<HierarchyItem> target,
                                              XFilterNode condition,
                                              int level)
   {
      if(condition == null) {
         return;
      }

      if(condition instanceof XSet) {
         XSet tmpXSet = (XSet) condition;
         int childCount = tmpXSet.getChildCount();

         for(int i = 0; i < childCount; i++) {
            XNode node = tmpXSet.getChild(i);

            if(node instanceof XFilterNode) {
               if(node instanceof XSet) {
                  XSet tmpChildXSet = (XSet) node;

                  constructConditionList(
                     target, tmpChildXSet, level + 1);

                  if(tmpChildXSet.getChildCount() > 0) {
                     XSet oldXSet = (XSet) condition;
                     XSet newXSet = new XSet(oldXSet.getRelation());

                     newXSet.setIsNot(oldXSet.isIsNot());
                     target.add(new XSetItem(newXSet, level));
                  }
               }
               else {
                  target.add(new XFilterNodeItem((XFilterNode) node, level));

                  XSet oldXSet = (XSet) condition;
                  XSet newXSet = new XSet(oldXSet.getRelation());

                  newXSet.setIsNot(oldXSet.isIsNot());

                  target.add(new XSetItem(newXSet, level));
               }
            }
         }
      }
      else {
         target.add(new XFilterNodeItem((XFilterNode) condition, level));
      }

      // delete last XSet
      int index = target.size() - 1;

      if(index >= 0 && index < target.size() && (index % 2 == 1)) {
         target.remove(index);
      }
   }

   /**
    * Gets the columns available for auto join.
    *
    * @param tables              the avaialable tables
    * @param metaProvider        the meta data provider for the datasource
    * @param metaInfoAvailable   meta data info is available
    * @return a map of available columns to use for auto join
    */
   public static Map<String, Object> getAutoJoinColumns(TableNode[] tables,
      MetaDataProvider metaProvider, boolean metaInfoAvailable)
   {
      Map<String, Object> availableColumns = new HashMap<>();

      if(metaInfoAvailable) {
         for(TableNode table : tables) {
            int numCols = table.getColumnCount();

            for(int j = 0; j < numCols; j++) {
               String col = table.getColumn(j);
               List relStrs = table.getForeignKeys(col);

               if(relStrs != null) {
                  availableColumns.put(table.getName() + "." + col, relStrs);
               }
            }
         }
      }
      else {
         for(int i = 0; i < tables.length - 1; i++) {
            for(int j = 0; j < tables[i].getColumnCount(); j++) {
               String col = tables[i].getColumn(j);

               if(availableColumns.containsKey(col)) {
                  continue;
               }

               for(int k = i + 1; k < tables.length; k++) {
                  for(int l = 0; l < tables[k].getColumnCount(); l++) {
                     if(tables[k].getColumn(l).equals(col)) {
                        @SuppressWarnings("unchecked")
                        List<String> colTables = (List<String>) availableColumns.get(col);

                        if(colTables == null) {
                           colTables = new ArrayList<>();
                           colTables.add(tables[i].getName());
                           availableColumns.put(col, colTables);
                        }

                        colTables.add(tables[k].getName());
                     }
                  }
               }
            }
         }

         Set<String> primaryKeys = new HashSet<>();

         for(TableNode table : tables) {
            try {
               XNode root = metaProvider.getPrimaryKeys(
                  (XNode) table.getUserObject());

               for(int i = 0; i < root.getChildCount(); i++) {
                  XNode key = root.getChild(i);
                  String pkColumn = (String) key.getAttribute("pkColumnName");

                  if(pkColumn != null) {
                     primaryKeys.add(pkColumn);
                  }
               }
            }
            catch(Exception ex) {
               LOG.warn(ex.getMessage(), ex);
            }
         }

         if(primaryKeys.size() > 0) {
            Iterator keys = availableColumns.keySet().iterator();

            while(keys.hasNext()) {
               String col = (String) keys.next();

               if(!primaryKeys.contains(col)) {
                  keys.remove();
               }
            }
         }
      }

      return availableColumns;
   }

   /**
    * Check if the column is primary key or not.
    */
   public static boolean isPrimaryKey(String columnName, XNode primaryKeys) {
      for(int i = 0; i < primaryKeys.getChildCount(); i++) {
         if(columnName.equals(
            primaryKeys.getChild(i).getAttribute("pkColumnName")))
         {
            return true;
         }

         if(primaryKeys.getChild(i) instanceof XSequenceNode) {
            XSequenceNode snode = (XSequenceNode) primaryKeys.getChild(i);

            if(snode.getChildCount() > 1) {
               return false;
            }

            for(int j = 0; j < snode.getChildCount(); j++) {
               if(columnName.equals(
                  snode.getChild(j).getAttribute("pkColumnName")))
               {
                  return true;
               }
            }
         }
      }

      return false;
   }

   /**
    * Add description from worksheet column to the target columnref.
    * @param ref     the target columnref which need to set description.
    * @param columns [description]
    */
   private static void addDescriptionFromWSColumn(DataRef ref, ColumnSelection columns) {
      if(ref == null) {
         return;
      }

      ColumnRef colRef = (ColumnRef) columns.findAttribute(ref);

      if(colRef != null) {
         addDescriptionFromColumn(ref, colRef);
         return;
      }

      String name = ref.getAttribute();

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         DataRef dref = columns.getAttribute(i);

         if(dref == null) {
            continue;
         }

         ColumnRef cref = (ColumnRef) dref;
         String alias = cref.getAlias();
         String name0 = alias != null && !"".equals(alias) ?
            alias : cref.getAttribute();

         if(name.equals(name0)) {
            addDescriptionFromColumn(ref, cref);
         }
      }
   }

   /**
    * Add description from source columnref to target.
    * @param target  the target field/column need to add description.
    * @param source the columnref which descriptoin comes from.
    */
   private static void addDescriptionFromColumn(DataRef target, ColumnRef source) {
      if(target instanceof BaseField) {
         ((BaseField) target).setDescription(source.getDescription());
      }
      else if(target instanceof ColumnRef) {
         ((ColumnRef) target).setDescription(source.getDescription());
      }
   }

   /**
    * Add descriptions from source of vs assembly.
    * @param assembly the vs asssembly name.
    * @param columns  the columnselectoin need add descriptions.
    */
   public static void addDescriptionsFromSource(VSAssembly assembly,
      ColumnSelection columns)
   {
      if(!(assembly instanceof DataVSAssembly) || columns == null) {
         return;
      }

      inetsoft.uql.asset.SourceInfo sinfo = ((DataVSAssembly) assembly).getSourceInfo();
      Viewsheet vs = assembly.getViewsheet();
      AssetEntry baseEntry = vs.getBaseEntry();

      if(sinfo == null || baseEntry == null) {
         return;
      }

      try {
         if(baseEntry.isLogicModel()) {
            // Do not directly change the assembly's SourceInfo prefix since certain logic assumes
            // that it is null. Instead clone the SourceInfo, set the prefix on the clone, and use
            // the clone to obtain the logical model descriptions
            if(sinfo.getPrefix() == null) {
               SourceInfo cinfo = (SourceInfo) sinfo.clone();
               cinfo.setPrefix(baseEntry.getProperty("prefix"));
               addDescriptionsFromLM(cinfo, columns);
            }
            else {
               addDescriptionsFromLM(sinfo, columns);
            }
         }
         else if(baseEntry.isWorksheet()){
            addDescriptionsFromWSTable(sinfo.getSource(), baseEntry, columns);
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to add descriptions from source.", ex);
      }
   }

   /**
    * Add descriptions from logical model.
    * @param sinfo   the sourceinfo to get logical model.
    * @param columns the columnselection need add descriptions.
    */
   private static void addDescriptionsFromLM(SourceInfo sinfo, ColumnSelection columns)
      throws Exception
   {
      if(sinfo == null) {
         return;
      }

      XRepository repository = XRepository.getRepository();
      XDataModel dataModel = repository.getDataModel(sinfo.getPrefix());

      if(dataModel != null) {
         XLogicalModel model = dataModel.getLogicalModel(sinfo.getSource());

         for(int i = 0; i < columns.getAttributeCount(); i++) {
            ColumnRef col = (ColumnRef) columns.getAttribute(i);
            addDescriptionForColumnRef(col, model);
         }
      }
   }

   /**
    * Add columns description from binding worksheet to target
    * assembly columnselection.
    * @param tname   the worksheet TableAssembly name.
    * @param wsEntry the asset entry of the binding worksheet.
    * @param columns the columnselection of the target assembly which
    * binding the worksheet.
    */
   private static void addDescriptionsFromWSTable(String tname,
      AssetEntry wsEntry, ColumnSelection columns)
      throws Exception
   {
      AssetRepository repository = AssetUtil.getAssetRepository(false);
      Worksheet sheet = (Worksheet) repository.getSheet(
         wsEntry, null, false, AssetContent.ALL);

      if(sheet == null) {
         return;
      }

      Assembly wsobj = sheet.getAssembly(tname);
      Assembly[] assemblies = sheet.getAssemblies();
      ColumnSelection columns1 = null;

      if(wsobj == null || assemblies == null || assemblies.length == 0) {
         return;
      }

      for(int i = 0; i < assemblies.length; i++) {
         if(Tool.equals(wsobj, assemblies[i])) {
            TableAssembly tassembly = (TableAssembly) assemblies[i];
            columns1 = tassembly.getColumnSelection();
            break;
         }
      }

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         DataRef ref = columns.getAttribute(i);
         addDescriptionFromWSColumn(ref, columns1);
      }
   }

   /**
    * Add descriptions from source of ws table assembly.
    * @param tassembly the vs asssembly name.
    * @param columns   the columnselectoin need add descriptions.
    */
   public static void addDescriptionsFromSource(TableAssembly tassembly, ColumnSelection columns) {
      try {
         if(tassembly instanceof BoundTableAssembly) {
            XUtil.addDescriptionsFromLM(
               ((BoundTableAssembly) tassembly).getSourceInfo(), columns);
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to add descriptions from source", ex);
      }
   }

   /**
    * Add description from logical model to the columnref.
    */
   private static void addDescriptionForColumnRef(ColumnRef col, XLogicalModel model) {
      if(col == null || model == null) {
         return;
      }

      DataRef dref = col.getDataRef();

      // logical model cannot add expression column directly, so just skip.
      if(dref == null || !(dref instanceof AttributeRef)) {
         return;
      }

      AttributeRef ref = (AttributeRef) col.getDataRef();
      XEntity entity = null;
      XAttribute attribute = null;

      if(ref.getEntity() == null) {
         String attr = ref.getAttribute();
         String[] cattr = attr.split(":");

         if(cattr.length == 2) {
            entity = model.getEntity(cattr[0]);
            attribute = entity == null ? null : entity.getAttribute(cattr[1]);
         }
      }
      else {
         entity = model.getEntity(ref.getEntity());
         attribute = entity == null ? null :
            entity.getAttribute(ref.getAttribute());
      }

      if(attribute != null) {
         col.setDescription(attribute.getDescription());
      }
   }

   /**
    * Return base table assembly by mirror table assembly.
    */
   public static TableAssembly getBaseTableAssembly(TableAssembly tassembly) {
      if(tassembly == null || !(tassembly instanceof MirrorTableAssembly)) {
         return tassembly;
      }

      TableAssembly assembly = (TableAssembly) tassembly.clone();

      while(assembly instanceof MirrorTableAssembly) {
         assembly = ((MirrorTableAssembly) assembly).getTableAssembly();
      }

      return assembly;
   }

   /**
    * Get the description of a entity.
    */
   public static String getEntityDescription(XLogicalModel lmodel, String ename)
      throws Exception
   {
      if(lmodel != null) {
         XEntity entity = lmodel.getEntity(ename);
         return entity == null ? null : entity.getDescription();
      }

      return null;
   }

   /**
    * Get the description of a logical model.
    * @param source the specified data source.
    * @param lname the name of the specified logical model.
    */
   public static String getLogicalModelDescription(String source, String lname)
      throws Exception
   {
      XRepository repository = XRepository.getRepository();
      XDataModel model = repository.getDataModel(source);

      return model == null ? "" : model.getLogicalModel(lname).getDescription();
   }

   public static void applyProperties(HikariConfig ds, Map<String, String> properties,
                                      String prefix, String dataSource)
   {
      applyProperties(ds, properties, prefix, dataSource, false);
   }

   public static void applyProperties(HikariConfig ds, Properties properties, String prefix,
                                      String dataSource, boolean jdbc4)
   {
      Map<String, String> map = new HashMap<>();

      for(String property : properties.stringPropertyNames()) {
         map.put(property, properties.getProperty(property));
      }

      applyProperties(ds, map, prefix, dataSource, jdbc4);
   }

   // apply hikari properties. all properties with the specified prefix are treated as data
   // source properties
   public static void applyProperties(HikariConfig ds, Map<String, String> properties,
                                      String prefix, String dataSource, boolean jdbc4)
   {
      BeanInfo beanInfo = null;

      for(Map.Entry<String, String> e : properties.entrySet()) {
         String propertyName = e.getKey();

         if(prefix.isEmpty() || propertyName.startsWith(prefix)) {
            String propertyValue = e.getValue();
            propertyName = propertyName.substring(prefix.length());

            if(!jdbc4 && "connectionTestQuery".equals(propertyName)) {
               ds.setConnectionTestQuery(propertyValue);
            }

            try {
               if(beanInfo == null) {
                  beanInfo = Introspector.getBeanInfo(ds.getClass());
               }

               for(PropertyDescriptor property :
                  beanInfo.getPropertyDescriptors())
               {
                  if(property.getName().equals(propertyName)) {
                     PropertyEditor editor =
                        property.createPropertyEditor(null);

                     if(editor == null) {
                        editor = PropertyEditorManager.findEditor(
                           property.getPropertyType());
                     }

                     if(editor != null) {
                        editor.setAsText(propertyValue);
                        property.getWriteMethod()
                           .invoke(ds, editor.getValue());
                     }
                     else {
                        LOG.warn(
                           "Failed to set connection property {} on data source {}, failed to " +
                           "get property editor for type: {}", propertyName, dataSource,
                           property.getPropertyType().getName());
                     }

                     break;
                  }
               }
            }
            catch(Exception ex) {
               LOG.warn(
                  "Failed to set connection pool property {} on data source {} to {}",
                  propertyName, dataSource, propertyValue, ex);
            }
         }
      }
   }

   public static void updateQueryFolderPermission(String oname, String nname, PermissionUpdater fn) {
      AssetEntry oentry =
         new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.QUERY_FOLDER, oname, null);
      AssetEntry nentry =
         new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.QUERY_FOLDER, nname, null);
      Resource oresource = AssetUtil.getSecurityResource(oentry);
      Resource nresource = AssetUtil.getSecurityResource(nentry);
      fn.updatePermission(oresource.getType(), oresource.getPath(), nresource.getPath());
   }

   public static String getScriptType(String schemaType) {
      String type;

      switch(schemaType) {
         case XSchema.BOOLEAN:
            type = "bool";
            break;
         case XSchema.BYTE:
         case XSchema.DECIMAL:
         case XSchema.DOUBLE:
         case XSchema.FLOAT:
         case XSchema.INTEGER:
         case XSchema.LONG:
         case XSchema.SHORT:
            type = "number";
            break;
         case XSchema.CHAR:
         case XSchema.CHARACTER:
         case XSchema.STRING:
            type = "string";
            break;
         case XSchema.DATE:
         case XSchema.TIME:
         case XSchema.TIME_INSTANT:
            type = "+Date";
            break;
         default:
            type = "?";
      }

      return type;
   }

   /**
    * Check if a datasource name is valid.
    *
    * @param repository the XRepository
    * @param dname the specified data source name
    * @return String valid, or appropriate error message for invalid name
    */
   public static String isDataSourceNameValid(XRepository repository,
                                              String dname, String parent)
   {
      String nameValidity = isNameValid(dname);

      if(!nameValidity.equals("Valid")) {
         return nameValidity;
      }

      Catalog catalog = Catalog.getCatalog();

      try {
         String[] names = repository.getDataSourceNames();
         String duplicate = catalog.getString("common.datasource.duplicateName") + ": ";

         for(String name : names) {
            if(dname.equals(name)) {
               return duplicate + dname;
            }
         }

         // the root folder is sent as "" or "/", but only null lists the root folders
         names = repository.getSubfolderNames(
            "".equals(parent) || "/".equals(parent) ? null : parent);

         for(String name : names) {
            name = DataSourceFolder.getDisplayName(name);

            if(Tool.equals(dname, name, false)) {
               return duplicate + dname;
            }
         }

         // don't add catalog.getString on the word since it was used to
         // compare with "Valid" in other files
         return "Valid";
      }
      catch(Exception ex) {
         LOG.debug("Failed to check data source name validity", ex);
         return catalog.getString("Invalid Name");
      }
   }

   /**
    * Check if a common name is valid. A valid name should not be null, empty,
    * or several symbols, such as "/", "\", "^", ":", "*", """, "|", "<", ">"
    * and "?", because of locking mechanism.
    *
    * @param name the common name.
    * @return String valid, or appropriate error message for invalid name.
    */
   public static String isNameValid(String name) {
      Catalog catalog = Catalog.getCatalog();

      if(name == null || name.trim().length() == 0) {
         return catalog.getString("common.datasource.nameNotEmpty");
      }

      if(name.equals("/")||name.equals("\\"))
      {
         return catalog.getString("Invalid Name") + ": \"" + name + "\"";
      }

      if(name.contains("/") || name.contains("\\")) {
         return catalog.getString("common.datasource.slashNotAllowed");
      }

      if(name.contains("^")) {
         return catalog.getString("common.datasource.specialCharNotAllowed");
      }

      if(name.contains(":") || name.contains("*") || name.contains("\"") || name.contains("|") ||
         name.contains("<") || name.contains(">") || name.contains("?"))
      {
         return catalog.getString("Invalid Name") + ": \"" + name + "\"";
      }

      return "Valid";
   }

   /**
    * Get additional connections.
    */
   public static String[] getConnections(XRepository rep, String dsname) {
      try {
         XDataSource ds = rep.getDataSource(dsname);

         if(ds instanceof AdditionalConnectionDataSource) {
            return ((AdditionalConnectionDataSource<?>) ds).getDataSourceNames();
         }
      }
      catch(RemoteException exc) {
         LOG.error(exc.getMessage(), exc);
      }


      return new String[] {};
   }

   /**
    * Return if the target ref is a date dimension.
    */
   public static boolean isDateDim(DataRef ref) {
      if(!(ref instanceof GroupField) && !(ref instanceof XDimensionRef)) {
         return false;
      }

      if(XSchema.isDateType(ref.getDataType())) {
         return true;
      }

      if(!XSchema.isNumericType(ref.getDataType())) {
         return false;
      }

      int dlevel = -1;

      if(ref instanceof XDimensionRef) {
         dlevel = ((XDimensionRef) ref).getDateLevel();
      }
      else if(ref instanceof GroupField) {
         OrderInfo order = ((GroupField) ref).getOrderInfo();
         dlevel = order.getOption();
      }

      return (dlevel & DateRangeRef.PART_DATE_GROUP) != 0;
   }

   /**
    * Find the date range ref.
    */
   public static DateRangeRef findDateRage(DataRef ref) {
      while(ref instanceof DataRefWrapper) {
         if(ref instanceof DateRangeRef) {
            return (DateRangeRef) ref;
         }

         ref = ((DataRefWrapper) ref).getDataRef();
      }

      return null;
   }

   public static boolean hasCustomBrowseDataQuery(XSourceInfo sourceInfo, DataRef column,
                                                  Principal user)
   {
      XLogicalModel lmodel = XUtil.getLogicModel(sourceInfo, user);

      if(lmodel == null) {
         return false;
      }

      String entity = column.getEntity();
      String attr = column.getAttribute();
      int idx = attr == null ? -1 : attr.indexOf(":");

      if(entity != null) {
         attr = AssetUtil.trimEntity(attr, entity);
      }
      else if(idx != -1) {
         entity = attr.substring(0, idx);
         attr = attr.substring(idx + 1);
      }

      if(entity == null) {
         return false;
      }

      XEntity xentity = lmodel.getEntity(entity);
      XAttribute xattr = xentity != null ? xentity.getAttribute(attr) : null;
      return xattr != null && xattr.getBrowseDataQuery() != null;
   }

   private static final Map<Integer,String[]> DEFAULT_PATTERN = new HashMap<>();

   static {
      DEFAULT_PATTERN.put(DateRangeRef.YEAR_INTERVAL, new String[]{"yyyy"});
      DEFAULT_PATTERN.put(DateRangeRef.YEAR_OF_FULL_WEEK, new String[]{"yyyy"});
      DEFAULT_PATTERN.put(DateRangeRef.QUARTER_INTERVAL, new String[]{"yyyy QQQ"});
      DEFAULT_PATTERN.put(DateRangeRef.QUARTER_OF_FULL_WEEK, new String[]{"yyyy QQQ"});
      DEFAULT_PATTERN.put(DateRangeRef.MONTH_INTERVAL, new String[]{"yyyy MMM"});
      DEFAULT_PATTERN.put(DateRangeRef.MONTH_OF_FULL_WEEK, new String[]{"yyyy MMM"});
      DEFAULT_PATTERN.put(DateRangeRef.WEEK_INTERVAL, new String[]{"yyyy-MM-dd"});
      DEFAULT_PATTERN.put(DateRangeRef.DAY_INTERVAL, new String[]{"yyyy-MM-dd"});
      DEFAULT_PATTERN.put(DateRangeRef.HOUR_INTERVAL, new String[]{"yyyy-MM-dd HH", "HH"});
      DEFAULT_PATTERN.put(DateRangeRef.MINUTE_INTERVAL, new String[]{"yyyy-MM-dd HH:mm", "HH:mm"});
      DEFAULT_PATTERN.put(DateRangeRef.SECOND_INTERVAL,
         new String[]{"yyyy-MM-dd HH:mm:ss", "HH:mm:ss"});
      DEFAULT_PATTERN.put(DateRangeRef.QUARTER_OF_YEAR_PART, new String[]{"QQQ"});
      DEFAULT_PATTERN.put(DateRangeRef.MONTH_OF_YEAR_PART, new String[]{"MMM"});
      DEFAULT_PATTERN.put(DateRangeRef.DAY_OF_WEEK_PART, new String[]{"EEE"});
   }

   public static final boolean SELECT_MAX = true;
   public static final boolean SELECT_MIN = false;

   // for portal data model, ignore additional connection.
   public static final String OUTER_MOSE_LAYER_DATABASE = "^default^";
   public static final String PORTAL_DATA = "portal_data";
   // a meta data request that replaces the cached result of its key with a fresh one
   public static final String REFRESH_META_DATA = "refresh_meta_data";
   public static final String DATASOURCE_ADDITIONAL = "additional";
   public static final String DATAMODEL_FOLDER_SPLITER = "^__^";
   public static final String DATAMODEL_PATH_SPLITER = "^";
   public static final String ADDITIONAL_DS_CONNECTOR = "::";

   private static final Logger LOG = LoggerFactory.getLogger(XUtil.class);
   private static final ThreadLocal<BiConsumer<AssetEntry, RunQueryOutcome>> RUN_QUERY_OBSERVER =
      new ThreadLocal<>();

   private static final String IDENTITY_KEY = XUtil.class.getName() + ".identity";
   private static final Lock IDENTITY_LOCK = new ReentrantLock();

   // @by stephenwebster, For bug1416867569612, add short term cache for getting
   // the applyAutoAliases result. This saves significant time when in a tight
   // loop, such as repeated calls to getAttributes
   // Created lazily (holder idiom) so loading XUtil does not require a live Spring context.
   private static DataCache<String, XPartition> partitionDataCache() {
      return PartitionCacheHolder.CACHE;
   }

   private static final class PartitionCacheHolder {
      static final DataCache<String, XPartition> CACHE = new DataCache<>(5, 1000);
   }

   @FunctionalInterface
   public interface PermissionUpdater {
      void updatePermission(ResourceType type, String oldResource, String newResource);
   }
}
