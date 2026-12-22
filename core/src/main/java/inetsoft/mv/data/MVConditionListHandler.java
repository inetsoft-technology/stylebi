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
package inetsoft.mv.data;

import inetsoft.mv.MVColumn;
import inetsoft.mv.MVDef;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.PreAssetQuery;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.jdbc.util.ConditionListHandler;
import inetsoft.util.script.FormulaContext;
import inetsoft.util.script.ScriptEnv;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.ScriptStateLint;
import inetsoft.util.script.graal.ScriptScope;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * MVConditionListHandler translates a selection from a data model into
 * a XFilterNode format.
 *
 * @version 11.2
 * @author InetSoft Technology Corp
 * @see XFilterNode
 */
public class MVConditionListHandler extends ConditionListHandler {
   /**
    * The condition node attribute telling XDimDictionary to match contains/starts
    * with/like conditions case sensitively, as the source database does.
    */
   public static final String LIKE_CASE_SENSITIVE = "likeCaseSensitive";
   /**
    * Attribute of a condition node whose comparison must follow Tool.compare instead of the
    * order of the dictionary (Condition.isMemoryOnly).
    */
   public static final String MEMORY_ORDER = "memoryOrder";

   public MVConditionListHandler(TableAssembly table, MV mv, VariableTable vars,
      MVDef def)
   {
      super();

      this.mvdef = def;
      this.table = table;
      this.mv = mv;
      this.vars = vars;
      Worksheet ws = table.getWorksheet();
      this.box = new AssetQuerySandbox(ws == null ? new Worksheet() : ws);
      this.box.setWSName(def.getWsId());

      // in the case a table's formula is rewritten, the tables are like:
      //   Query2 (condition: col1 = ...)
      //   Query2_O (columns: Count_Query2_O_col1 ...)
      // In this case the MV contains the data for Query2_O, so if the
      // condition is applied on the MV, the column (col1) is not found
      // here we map col1 to Count_Query2_O_col1 to avoid the problem
      if(table instanceof MirrorTableAssembly &&
         !table.getName().equals(mvdef.getMVTable()))
      {
         MirrorTableAssembly mirror = (MirrorTableAssembly) table;
         ColumnSelection subcols =
            ((TableAssembly) mirror.getAssembly()).getColumnSelection();

         for(int i = 0 ; i < subcols.getAttributeCount(); i++) {
            DataRef ref = subcols.getAttribute(i);
            ref = ((ColumnRef) ref).getDataRef();

            if(ref instanceof AliasDataRef) {
               AliasDataRef aref = (AliasDataRef) ref;
               String oname = aref.getDataRef().getAttribute();

               // if the original column doesn't exist in the MV, map it
               // to the aliased name in the condition
               if(mv.indexOfHeader(oname, 0) < 0) {
                  // e.g. col1 -> Count_query1_col1
                  colmap.put(oname, aref.getAttribute());
               }
            }
         }
      }
   }

   /**
    * Create XFilterNode.
    */
   @Override
   protected XFilterNode createCondNode(Condition cond,
                                        XExpression field,
                                        VariableTable vars)
   {
      // the column kind is unknown here, so the database's LIKE rule is not applied
      return createCondNode(cond, field, vars, false);
   }

   /**
    * Create XFilterNode.
    *
    * @param dbEvaluated true if the column of the condition is known to be evaluated by the
    *                    source database, so the database's LIKE case sensitivity applies.
    */
   protected XFilterNode createCondNode(Condition cond, XExpression field,
                                        VariableTable vars, boolean dbEvaluated)
   {
      XFilterNode condnode = null;
      Object val = null;
      int vcnt = cond.getValueCount();
      String op = getOP(cond);

      // Bug #83269: text that is not a number (e.g. abc from a text input variable) matches no
      // row of a numeric column, it must not become the default value 0. 'in {}' matches no
      // row, and the negation matches the non-null rows ('is not null'), as the "col <> col" of
      // the sql query.
      if(cond.isNonNumericComparison()) {
         if(cond.isNegated()) {
            condnode = new XBinaryCondition(field, new XExpression(null, XExpression.VALUE), "null");
            condnode.setIsNot(true);
         }
         else {
            condnode = new XBinaryCondition(
               field, new XExpression(new Object[0], XExpression.VALUE), "IN");
         }

         return condnode;
      }

      // fix bug1329125428467, if the op is ">" or "<" or "=",
      // only get the first value as condition value
      if(vcnt > 1 && !(op.startsWith(">") || op.startsWith("<") || op.equals("="))) {
         List<Object> items = new ArrayList<>();

         for(int i = 0; i < vcnt; i++) {
            // bug #83269: text that is not a number matches nothing in a one of, it is left out
            if(cond.isNonNumericOneOfValue(cond.getValues().get(i))) {
               continue;
            }

            Object obj = cond.getComparisonValue(i);

            if(obj instanceof ExpressionValue) {
               obj = executeScript(cond, (ExpressionValue) obj, i, mvcol);
            }

            items.add(obj);
         }

         val = items.toArray();
      }
      else {
         val = cond.getComparisonValue(0);

         if(val instanceof ExpressionValue) {
            val = executeScript(cond, (ExpressionValue) val, 0, mvcol);
         }
      }

      XExpression exp = new XExpression(val, XExpression.VALUE);
      condnode = new XBinaryCondition(field, exp, op);
      condnode.setIsNot(cond.isNegated());

      // Bug #80152: only a column the database evaluates follows the database's LIKE rule.
      // A column computed in memory (script expression, range/named group) follows the
      // global string comparison setting, as it does without the MV.
      if(likeCaseSensitive != null && dbEvaluated) {
         condnode.setAttribute(LIKE_CASE_SENSITIVE, likeCaseSensitive.toString());
      }

      // Bug #83086: the range of a composite slider on a string column must be evaluated with
      // the order of the slider ticks, not the (case sensitive) order of the MV dictionary
      if(cond.isMemoryOnly()) {
         condnode.setAttribute(MEMORY_ORDER, "true");
      }

      return condnode;
   }

   /**
    * Set whether the LIKE of the source database is case sensitive. If set, the
    * contains/starts with/like conditions are matched in the MV the same way. If null
    * (default), the global string comparison setting applies.
    */
   public void setLikeCaseSensitive(Boolean likeCaseSensitive) {
      this.likeCaseSensitive = likeCaseSensitive;
   }

   /**
    * Get the LIKE case sensitivity of the data source of a table to be applied to the
    * conditions on the MV of the table.
    *
    * @param table  the table the MV is queried for.
    * @param helper the sql helper of the table, may be null.
    *
    * @return TRUE if the table reads a single data source whose LIKE is case
    * sensitive, null if unknown or the source can't be determined.
    */
   public static Boolean getLikeCaseSensitivity(TableAssembly table, SQLHelper helper) {
      try {
         if(helper == null || !Boolean.TRUE.equals(helper.getLikeCaseSensitivity())) {
            return null;
         }

         Set<String> sources = new HashSet<>();

         // a table that reads several sources (or any non-database source) is joined
         // or filtered in memory without the database's semantics
         if(!collectSources(table, sources) || sources.size() != 1) {
            return null;
         }

         return Boolean.TRUE;
      }
      catch(Exception ex) {
         LOG.debug("Failed to get the LIKE case sensitivity of table {}", table, ex);
         return null;
      }
   }

   private static boolean collectSources(TableAssembly table, Set<String> sources) {
      if(table instanceof BoundTableAssembly) {
         sources.add(((BoundTableAssembly) table).getSource());
         return true;
      }

      if(table instanceof ComposedTableAssembly) {
         TableAssembly[] tables = ((ComposedTableAssembly) table).getTableAssemblies(false);

         for(int i = 0; tables != null && i < tables.length; i++) {
            if(!collectSources(tables[i], sources)) {
               return false;
            }
         }

         return true;
      }

      return false;
   }

   /**
    * Execute the mv condition.
    */
   public Object executeScript(Condition cond, ExpressionValue eval, int idx,
                               MVColumn mvcol)
   {
      if(eval == null) {
         return null;
      }

      Object val = null;
      String exp = eval.getExpression();
      ScriptEnv senv = box.getScriptEnv();
      MVScriptable scriptable = new MVScriptable(mvdef, mvcol, mv);
      // a condition expression is written by end users, run it restricted (bug #77396)
      boolean restricted = FormulaContext.isRestricted();

      try {
         FormulaContext.setRestricted(true);

         if(box.isScriptPoolMode()) {
            // pool mode: MV is this exec's own name, not an env global that every pooled
            // context would replay (bug #76960, spec §6.6)
            ScriptScope scope = new MVExecScope(scriptable, box.getScope());
            val = senv.exec(ScriptStateLint.checkCondition(senv.compile(exp), exp, scope, "MV condition"),
                            scope, null, box.getWorksheet());
         }
         else {
            senv.put("MV", scriptable);
            val = senv.exec(ScriptStateLint.checkCondition(senv.compile(exp), exp, box.getScope(),
               "MV condition"), box.getScope(), null, box.getWorksheet());
         }
      }
      catch(Exception ex) {
         // keep unavailable data or a load failure as the cause (bug #78450)
         ScriptException sex = new ScriptException("MV Script error: " + ex.getMessage(),
                                                   DataUnavailable.causeInChain(ex));
         sex.setStopped(ScriptTimeoutGuard.isStop(ex));
         throw sex;
      }
      finally {
         FormulaContext.setRestricted(restricted);
      }

      val = PreAssetQuery.getScriptValue(val, cond);
      cond.setValue(idx, val);

      return val;
   }

   /**
    * Get the transformed operation.
    */
   private String getOP(Condition cond) {
      String op = null;
      int operation = cond.getOperation();

      switch(operation) {
         case XCondition.ONE_OF:
            op = "IN";
            break;
         case XCondition.BETWEEN:
            op = "BETWEEN";
            break;
         case XCondition.LESS_THAN:
            op = cond.isEqual() ? "<=" : "<";
            break;
         case XCondition.GREATER_THAN:
            op = cond.isEqual() ? ">=" : ">";
            break;
         case XCondition.EQUAL_TO:
            op = "=";
            break;
         case XCondition.NULL:
            op = "null";
            break;
         // start with and contains will be converted to in
         case XCondition.STARTING_WITH:
            op = "STARTSWITH"; // like
            break;
         case XCondition.CONTAINS:
            op = "CONTAINS"; // like
            break;
         case XCondition.LIKE:
            op = "LIKE";
            break;
         default:
            throw new RuntimeException("Unsupported operation found: " +
                                       operation);
      }

      return op;
   }

   /**
    * Create XFilterNode Item.
    */
   @Override
   protected XFilterNodeItem createItem(ConditionItem item,
                                        VariableTable vars)
   {
      Condition cond = item.getCondition();
      DataRef dref = item.getAttribute();
      cond.replaceVariable(vars);
      XExpression field = createXExpression(dref);
      XFilterNode condnode = createCondNode(cond, field, vars, isDbEvaluated(resolveSourceColumn(dref)));
      return new XFilterNodeItem(condnode, item.getLevel());
   }

   /**
    * Check if the source database computes the values of a column of the table, resolved the
    * same way as the column of a condition (Bug #84772: a group follows the rule of a
    * condition on it).
    */
   boolean isDbEvaluatedColumn(DataRef dref) {
      return isDbEvaluated(resolveSourceColumn(dref));
   }

   /**
    * Get the column that defines the values of a condition column. The MV transformers move a
    * condition up through a mirror/composed table and rewrite its column to a plain
    * attribute of the child table (AssetUtil.getOuterAttribute), which erases whether the
    * column is a physical column, an SQL expression or a script expression. The kind is
    * restored here from the child table's own column. The MV column does not keep it either.
    *
    * @return the column of the table that defines the values, or the condition column
    * itself if it can't be resolved.
    */
   private DataRef resolveSourceColumn(DataRef dref) {
      DataRef ref = dref;

      for(int i = 0; i < 20; i++) {
         AttributeRef attr = getOuterAttribute(ref);

         if(attr == null) {
            return ref;
         }

         TableAssembly owner = findTable(table, attr.getEntity(), 0);
         ColumnRef source = null;

         if(owner != null) {
            ColumnSelection cols = owner.getColumnSelection(false);

            for(int j = 0; cols != null && j < cols.getAttributeCount(); j++) {
               DataRef col = cols.getAttribute(j);

               if(col instanceof ColumnRef && attr.getAttribute().equals(col.getAttribute())) {
                  source = (ColumnRef) col;
                  break;
               }
            }
         }

         if(source == null) {
            return ref;
         }

         // a column of a bound table is the real kind, a column of a mirror/composed table
         // refers to its child table
         if(!(owner instanceof ComposedTableAssembly)) {
            return source;
         }

         ref = source;
      }

      return ref;
   }

   /**
    * Get the attribute of a table column (entity set) if the reference is only a reference to
    * a column of a child table.
    */
   private static AttributeRef getOuterAttribute(DataRef ref) {
      while(ref instanceof ColumnRef || ref instanceof GroupRef) {
         ref = ref instanceof ColumnRef ? ((ColumnRef) ref).getDataRef() :
            ((GroupRef) ref).getDataRef();
      }

      if(ref instanceof AttributeRef && ref.getEntity() != null) {
         return (AttributeRef) ref;
      }

      return null;
   }

   private static TableAssembly findTable(TableAssembly table, String name, int depth) {
      if(table == null || name == null || depth > 20) {
         return null;
      }

      if(name.equals(table.getName())) {
         return table;
      }

      if(table instanceof ComposedTableAssembly) {
         TableAssembly[] tables = ((ComposedTableAssembly) table).getTableAssemblies(false);

         for(int i = 0; tables != null && i < tables.length; i++) {
            TableAssembly found = findTable(tables[i], name, depth + 1);

            if(found != null) {
               return found;
            }
         }
      }

      Worksheet ws = table.getWorksheet();
      Assembly assembly = ws == null ? null : ws.getAssembly(name);
      return assembly instanceof TableAssembly ? (TableAssembly) assembly : null;
   }

   /**
    * Check if the values of a column are computed by the source database, i.e. a physical
    * column or an SQL expression. Anything else (script expression, date/numeric range, named
    * group, aggregate) is computed in memory, and unknown is treated as in memory.
    */
   static boolean isDbEvaluated(DataRef dref) {
      for(int i = 0; i < 20 && dref != null; i++) {
         if(dref instanceof ColumnRef) {
            ColumnRef col = (ColumnRef) dref;
            dref = col.getDataRef();

            // the SQL flag of the column decides a worksheet expression column
            if(dref instanceof ExpressionRef && !(dref instanceof AliasDataRef)) {
               return col.isSQL() || ((ExpressionRef) dref).isSQL();
            }
         }
         else if(dref instanceof GroupRef) {
            dref = ((GroupRef) dref).getDataRef();
         }
         else if(dref instanceof AliasDataRef) {
            dref = ((AliasDataRef) dref).getDataRef();
         }
         else if(dref instanceof ExpressionRef) {
            return ((ExpressionRef) dref).isSQL();
         }
         else {
            return dref instanceof AttributeRef;
         }
      }

      return false;
   }

   /**
    * Create XExpression.
    */
   private XExpression createXExpression(DataRef dref) {
      String attrName = MVDef.getMVHeader(dref);
      String ftype = XExpression.FIELD;
      String subattr = colmap.get(attrName);
      mvcol = getMVColumn(attrName);

      if(subattr != null) {
         attrName = subattr;
      }

      return new XExpression(attrName, ftype);
   }

   /**
    * Convert an attribute to an XExpression.
    */
   @Override
   protected XExpression attributeToExpression(DataRef dref) {
      return createXExpression(dref);
   }

   /**
    * Convert a DataRef to an XExpression.
    */
   @Override
   protected XExpression dataRefToExpression(DataRef dref) {
      return createXExpression(dref);
   }

   /**
    * Get the mv column.
    */
   public MVColumn getMVColumn(String name) {
      MVColumn mvcol = mvdef.getColumn(name, true);

      if(mvcol == null) {
         mvcol = mvdef.getColumn(name, false);
      }

      return mvcol;
   }

   // column name in mirror mapping to sub-table (with formula rewrite)
   private Map<String, String> colmap = new HashMap<>();
   private MVDef mvdef;
   private TableAssembly table;
   private static final Logger LOG = LoggerFactory.getLogger(MVConditionListHandler.class);
   private MVColumn mvcol;
   private Boolean likeCaseSensitive;
   private MV mv;
   private VariableTable vars;
   private AssetQuerySandbox box;

   /**
    * The exec scope of a pooled MV condition script: {@code MV}, then the sandbox scope. A
    * write to any other name goes to the sandbox scope, as it did when that was the root.
    */
   static final class MVExecScope implements ScriptScope {
      MVExecScope(Object mv, ScriptScope parent) {
         this.mv = mv;
         this.parent = parent;
      }

      @Override
      public Object getMember(String name) {
         return "MV".equals(name) ? mv : null;
      }

      @Override
      public boolean hasMember(String name) {
         return "MV".equals(name);
      }

      @Override
      public void putMember(String name, Object value) {
         if(!"MV".equals(name)) {
            parent.putMember(name, value);
         }
      }

      @Override
      public Object[] getMemberKeys() {
         return new Object[] { "MV" };
      }

      @Override
      public ScriptScope getParentScope() {
         return parent;
      }

      private final Object mv;
      private final ScriptScope parent;
   }
}
