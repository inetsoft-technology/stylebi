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

import inetsoft.uql.ColumnSelection;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.*;
import inetsoft.uql.erm.vpm.VpmProcessor;
import inetsoft.uql.jdbc.JDBCQuery;
import inetsoft.uql.jdbc.UniformSQL;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.util.XUtil;

import java.util.*;

/**
 * The columns that a security rule takes out of the SQL text of a table. The table still offers
 * them, and the conditions on them are left out of its queries, so a card can't use them. Tables
 * of other kinds don't offer the columns that a rule hides.
 */
class KpiHiddenColumns {
   KpiHiddenColumns(AssetQuerySandbox box) {
      this.box = box;
   }

   /**
    * Get the names in lower case of the columns of a table that are hidden. No query is run.
    */
   Set<String> find(TableAssembly table) throws Exception {
      return box == null || !box.isVPMEnabled() ? Set.of() : find0(table);
   }

   private Set<String> find0(TableAssembly table) throws Exception {
      if(table instanceof SQLBoundTableAssembly bound) {
         return findBound(bound);
      }

      if(!(table instanceof ComposedTableAssembly composed)) {
         return Set.of();
      }

      Map<String, Set<String>> hidden = new HashMap<>();
      TableAssembly[] bases = composed.getTableAssemblies(true);

      for(TableAssembly base : bases == null ? new TableAssembly[0] : bases) {
         Set<String> names = base == null ? Set.of() : find0(base);

         if(!names.isEmpty()) {
            hidden.put(base.getName(), names);
         }
      }

      return hidden.isEmpty() ? Set.of() : collect(table, ref -> {
         Set<String> names = ref.getEntity() != null ? hidden.get(ref.getEntity()) :
            bases.length == 1 ? hidden.get(bases[0].getName()) : null;
         return names != null && names.contains(lower(ref.getAttribute()));
      });
   }

   private Set<String> findBound(SQLBoundTableAssembly table) throws Exception {
      JDBCQuery query = ((SQLBoundTableAssemblyInfo) table.getTableInfo()).getQuery();

      if(query == null || !(query.getSQLDefinition() instanceof UniformSQL)) {
         return Set.of();
      }

      // the enterprise edition changes a copy
      JDBCQuery copy = (JDBCQuery) query.clone();
      copy.setVPMEnabled(true);
      VariableTable vars = box.getVariableTable();
      JDBCQuery visible = (JDBCQuery) VpmProcessor.getInstance().applyHiddenColumns(
         copy, vars == null ? new VariableTable() : vars.clone(), box.getUser());
      UniformSQL sql = (UniformSQL) copy.getSQLDefinition();
      UniformSQL left = (UniformSQL) visible.getSQLDefinition();
      Set<String> names;

      if(XUtil.isParsedSQL(sql)) {
         names = getNames(sql.getSelection());
         names.removeAll(getNames(left.getSelection()));
      }
      // only the text is changed
      else if(!Objects.equals(sql.getSQLString(), left.getSQLString())) {
         names = getRuleNames(visible.getProperty(RULE));
      }
      else {
         return Set.of();
      }

      return names.isEmpty() ? names :
         collect(table, ref -> names.contains(lower(ref.getAttribute())));
   }

   private static Set<String> collect(TableAssembly table,
                                      java.util.function.Predicate<AttributeRef> hidden)
   {
      Set<String> names = new HashSet<>();
      ColumnSelection columns = table.getColumnSelection(false);

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         DataRef column = columns.getAttribute(i);
         DataRef ref = column;

         // a date level reads its date. What another expression gives without a column isn't known
         while(ref instanceof ColumnRef || ref instanceof DateRangeRef) {
            ref = ((DataRefWrapper) ref).getDataRef();
         }

         if(ref instanceof AttributeRef attribute && hidden.test(attribute)) {
            String alias = column instanceof ColumnRef named ? named.getAlias() : null;
            names.add(lower(alias == null || alias.isEmpty() ? column.getAttribute() : alias));
         }
      }

      return names;
   }

   private static Set<String> getNames(XSelection selection) {
      Set<String> names = new HashSet<>();

      for(int i = 0; selection != null && i < selection.getColumnCount(); i++) {
         String alias = selection.getAlias(i);
         names.add(alias == null || alias.isEmpty() ? getLastName(selection.getColumn(i)) :
                      lower(alias));
      }

      return names;
   }

   /**
    * Get the column names of a list like "[orders.odate, orders.amount]".
    */
   private static Set<String> getRuleNames(Object rule) {
      Set<String> names = new HashSet<>();
      String list = rule == null ? "" : rule.toString().replaceAll("^\\[|]$", "");

      for(String column : list.split(",")) {
         if(!column.isBlank()) {
            names.add(getLastName(column.trim()));
         }
      }

      return names;
   }

   private static String getLastName(String path) {
      return lower(path.substring(path.lastIndexOf('.') + 1).replaceAll("^[\"`\\[]|[\"`\\]]$", ""));
   }

   static String lower(String name) {
      return name == null ? "" : name.toLowerCase(Locale.ROOT);
   }

   private static final String RULE = "vpmHiddenColumns";
   private final AssetQuerySandbox box;
}
