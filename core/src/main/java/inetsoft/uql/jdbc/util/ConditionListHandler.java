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

import inetsoft.uql.*;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.erm.*;
import inetsoft.uql.jdbc.*;
import inetsoft.util.CoreTool;
import inetsoft.util.Queue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Time;
import java.sql.Types;
import java.util.*;

/**
 * ConditionListHandler translates a selection from a data model into
 * a XFilterNode format.
 *
 * @version 8.0
 * @author InetSoft Technology Corp
 * @see XFilterNode
 */
public class ConditionListHandler {
   /**
    * Create a ConditionListHandler that translate the specified
    * condition list into XFilterNode format.
    */
   public ConditionListHandler() {
      super();
      prefix = "dataselcond";
   }

   /**
    * Create a ConditionListHandler that translate the specified
    * condition list into XFilterNode format.
    * @param replaceVariables determines whether variables will be replaced
    */
   public ConditionListHandler(boolean replaceVariables) {
      this();
      this.replaceVariables = replaceVariables;
   }

   /**
    * Generates an <code>XFilterNode</code> object that can be used by
    * <code>JDBCModelHandler</code>.
    * @param conditions conditionlist object
    * @param sql a uniformed sql.
    * @param partition the data model from which the attributes were taken.
    * @param vars variable values for the query.
    * @return a XFilterNode object.
    */
   public XFilterNode createXFilterNode(ConditionList conditions,
                                        UniformSQL sql, VariableTable vars,
                                        XPartition partition,
                                        XLogicalModel lmodel) {
      this.sql = sql;
      this.lmodel = lmodel;
      this.partition = partition;
      Queue queue = new Queue();
      conditions.validate();
      oracleBlankPartners = findOracleBlankPartners(conditions);

      for(int i = 0, varcnt = 1; i < conditions.getSize(); i++) {
         HierarchyItem item = (HierarchyItem) conditions.getItem(i);

         if(item instanceof ConditionItem) {
            final ConditionItem citem = (ConditionItem) item;
            queue.enqueue(createItem(citem, vars));
         }
         else if(item instanceof JunctionOperator) {
            final JunctionOperator jitem = (JunctionOperator) item;
            queue.enqueue(createItem(jitem));
         }
      }

      XFilterNode root = walk(queue);
      return root;
   }

   /**
    * Generates an <code>XFilterNode</code> object
    * @param conditions conditionlist object
    * @param sql a uniformed sql.
    * @param vars variable values for the query.
    * @return a XFilterNode object.
    */
   public XFilterNode createXFilterNode(ConditionList conditions,
                                        UniformSQL sql, VariableTable vars) {
      this.sql = sql;
      // @by davyc, the original logic for enhance between is wrong
      conditions = ConditionUtil.expandBetween(conditions, vars);
      oracleBlankPartners = findOracleBlankPartners(conditions);
      Queue queue = new Queue();

      for(int i = 0, varcnt = 1; i < conditions.getSize(); i++) {
         HierarchyItem item = (HierarchyItem) conditions.getItem(i);

         if(item instanceof ConditionItem) {
            final ConditionItem citem = (ConditionItem) item;
            final XFilterNodeItem xfni = createItem(citem, vars);
            queue.enqueue(xfni);
         }
         else if(item instanceof JunctionOperator) {
            final JunctionOperator jitem = (JunctionOperator) item;
            queue.enqueue(createItem(jitem));
         }
      }

      XFilterNode root = walk(queue);
      return root;
   }

   /**
    * Generates an <code>XFilterNode</code> object
    *
    * @param list a list of HierarchyItem objects.
    *
    * @return a XFilterNode object.
    */
   public XFilterNode createXFilterNode(HierarchyList list) {
      /* @by jasons createXFilterNode needs to take the precedence of junction
         operators into account (AND should be evaluated before OR). To ensure
         this, the following algorithm is used, using the parseClause() function
         recursively.

         1  find indices of OR's at current level
         2  if clause has OR's at current level
            3  create OR XSet
            4  split clause into subclauses at OR junctions
            5  for each subclause
               6  call step 1 for subclause
               7  append result to XSet
            8  return XSet
         9  else (clause has no OR's at current level)
            10 find indices of AND's at current level
            11 if clause has AND's at current level
               12 create AND XSet
               13 split clause into subclauses at AND junctions
               14 for each subclause
                  15 call step 1 for subclause
                  16 append result to XSet
               17 return XSet
            18 else (clause has no AND's at current level)
               19 if clause has only one item
                  20 return XFilterNode of item
               21 else (clause has more than one item)
                  22 increment the current level
                  23 call step 1 for clause
                  24 return result

         the clause (A and B or C and D) will result in the tree:
            or
            /\
         and  and
         / \  / \
         A B  C D

         and the clause ((A or B) and (C or D)) will result in the tree:
            and
            / \
          or   or
          /\   /\
         A  B C  D

         which are correct, based on the grouping and precedence of the junction
         operators.
      */
      HierarchyItem[] clause = new HierarchyItem[list.getSize()];

      for(int i = 0; i < clause.length; i++) {
         clause[i] = list.getItem(i);
      }

      return parseClause(clause, 0);
   }

   /**
    * Create XFilterNode Item.
    */
   protected XFilterNodeItem createItem(ConditionItem item, VariableTable vars)
   {
      Condition cond = item.getCondition();
      DataRef dref = item.getAttribute();
      String ent = dref.getEntity();
      XExpression field;

      if(replaceVariables) {
         cond.replaceVariable(vars);
      }

      // process the condition defined on an expressionRef
      if(ent == null || ent.equals("") || dref instanceof ExpressionRef) {
         field = attributeToExpression(dref);
      }
      else {
         field = dataRefToExpression(dref);
      }

      XFilterNode condnode = createItemNode(item, cond, field, vars);
      return new XFilterNodeItem(condnode, item.getLevel());
   }

   /**
    * Create the filter node of a condition item on the field built for it. Subclasses that
    * build the field their own way in createItem must call this, not createCondNode directly,
    * so the "= ''" of an Oracle blank pair is pushed as never true (#82547, #83180).
    * @param item the condition item, as it is in the list passed to createXFilterNode.
    * @param cond the item's condition.
    * @param field the expression of the item's attribute.
    * @param vars variable values for the query.
    */
   protected XFilterNode createItemNode(ConditionItem item, Condition cond, XExpression field,
                                        VariableTable vars)
   {
      if(oracleBlankPartners.contains(item)) {
         return createNoRowNode(field, cond.isNegated());
      }

      // Bug #83604: Oracle stores '' as NULL, so an unpaired "not (col = '')" is unknown for
      // every row. In memory every non-null value differs from '', so push "col is not null".
      if(cond != null && cond.isNegated() && isOracle() && isEmptyStringItem(item)) {
         XUnaryCondition notNull = new XUnaryCondition(field, "IS NULL");
         notNull.setIsNot(true);
         return notNull;
      }

      return createCondNode(cond, field, vars);
   }

   /**
    * Bug #83755: check if the condition is a negated "one of" of a string or char column on an
    * Oracle data source, whose pushed list must not hold ''.
    */
   private boolean isOracleNegatedStringOneOf(Condition cond) {
      String type = cond.getType();
      return cond.getOperation() == XCondition.ONE_OF && cond.isNegated() && isOracle() &&
         (inetsoft.uql.schema.XSchema.STRING.equals(type) ||
          inetsoft.uql.schema.XSchema.CHAR.equals(type));
   }

   /**
    * @return a copy of the array without its '' elements (the array itself is not changed).
    */
   private static Object[] removeBlank(Object[] arr) {
      List<Object> kept = new ArrayList<>(arr.length);

      for(Object elem : arr) {
         if(!"".equals(elem)) {
            kept.add(elem);
         }
      }

      return kept.toArray();
   }

   private boolean isOracle() {
      return sql != null && sql.getDataSource() instanceof JDBCDataSource &&
         ((JDBCDataSource) sql.getDataSource()).getDatabaseType() == JDBCDataSource.JDBC_ORACLE;
   }

   /**
    * Bug #82547: Oracle stores '' as NULL, so "col = ''" is unknown for every row, and so is
    * its negation. In memory a row of an Oracle column never holds '', so "= ''" is false for
    * every row and its negation true. A blank cell or member is the pair
    * "col is null or col = ''", negated "col is not null and not (col = '')" (e.g. the Others
    * of a crosstab that shows the blank, the Others of a named group with a blank member).
    * Pushed as is, the
    * negated pair keeps no row on Oracle. So on Oracle the "= ''" of such a pair is pushed as
    * a condition that is false for every row (see createNoRowNode), which gives the same rows
    * as in memory, i.e. the pair's "is null" alone. A "= ''" that is not paired with an
    * "is null" of the same column is left as is, except that an unpaired negated one is pushed
    * as "is not null" (#83604, see createItemNode).
    * @return the "= ''" items of the blank pairs in the list, empty if not on Oracle.
    */
   private Set<ConditionItem> findOracleBlankPartners(ConditionList conds) {
      if(sql == null || !(sql.getDataSource() instanceof JDBCDataSource) ||
         ((JDBCDataSource) sql.getDataSource()).getDatabaseType() != JDBCDataSource.JDBC_ORACLE)
      {
         return Collections.emptySet();
      }

      Set<ConditionItem> partners = Collections.newSetFromMap(new IdentityHashMap<>());

      for(int i = 0; i < conds.getSize(); i++) {
         if(conds.getItem(i) instanceof ConditionItem item && isEmptyStringItem(item) &&
            (isBlankPair(conds, i, i - 2) || isBlankPair(conds, i, i + 2)))
         {
            partners.add(item);
         }
      }

      return partners;
   }

   /**
    * Check if a string condition is "= ''".
    */
   private static boolean isEmptyStringItem(ConditionItem item) {
      Condition cond = item.getCondition();

      String type = cond == null ? null : cond.getType();

      if(cond == null || cond.getOperation() != XCondition.EQUAL_TO ||
         cond.getValueCount() != 1 || !(inetsoft.uql.schema.XSchema.STRING.equals(type) ||
         inetsoft.uql.schema.XSchema.CHAR.equals(type)))
      {
         return false;
      }

      Object val = cond.getValues().get(0);
      return "".equals(val) || XConstants.CONDITION_EMPTY_STRING.equals(val);
   }

   /**
    * Check if the "= ''" item and the item next to it are a blank pair: "is null" of the same
    * column with the same negation, joined by or (and if negated).
    */
   private static boolean isBlankPair(ConditionList conds, int empty, int other) {
      if(other < 0 || other >= conds.getSize() ||
         !(conds.getItem(other) instanceof ConditionItem item) ||
         !(conds.getItem((empty + other) / 2) instanceof JunctionOperator junction))
      {
         return false;
      }

      ConditionItem emptyItem = (ConditionItem) conds.getItem(empty);
      Condition cond = item.getCondition();
      boolean negated = emptyItem.getCondition().isNegated();

      return cond != null && cond.getOperation() == XCondition.NULL &&
         cond.isNegated() == negated &&
         Objects.equals(item.getAttribute(), emptyItem.getAttribute()) &&
         junction.getJunction() == (negated ? JunctionOperator.AND : JunctionOperator.OR);
   }

   /**
    * Create "(field is null and field is not null)", which is false for every row (null too),
    * so that its negation is true for every row.
    */
   private static XFilterNode createNoRowNode(XExpression field, boolean negated) {
      XUnaryCondition notNull = new XUnaryCondition(field, "IS NULL");
      notNull.setIsNot(true);
      XSet set = new XSet(XSet.AND);
      set.addChild(new XUnaryCondition(field, "IS NULL"));
      set.addChild(notNull);
      set.setIsNot(negated);
      return set;
   }

   /**
    * Convert an attribute to an XExpression.
    */
   protected XExpression attributeToExpression(DataRef dref) {
      String attrName = dref instanceof ExpressionRef ?
         ((ExpressionRef) dref).getExpression() : dref.getAttribute();
      String ftype = dref instanceof ExpressionRef ?
         XExpression.EXPRESSION : XExpression.FIELD;
      return new XExpression(attrName, ftype);
   }

   /**
    * Convert a DataRef to an XExpression.
    */
   protected XExpression dataRefToExpression(DataRef dref) {
      if(lmodel != null && partition != null) {
         return attributeToExpression0(dref);
      }
      else {
         return columnToExpression(dref);
      }
   }

   /**
    * Convert an entity attribute to a field expression.
    * The corresponding table is added to the UniformSQL.
    */
   private XExpression attributeToExpression0(DataRef dref) {
      String ent = dref.getEntity();
      XEntity entity = lmodel.getEntity(ent);

      if(entity == null) {
         throw new RuntimeException("Entity not found in logical model: " +
                                    dref.getEntity());
      }

      XAttribute xattr = entity.getAttribute(dref.getAttribute());

      if(xattr == null) {
         throw new RuntimeException("Attribute not found in entity[" +
                                    entity.getName() + "]: " +
                                    dref.getAttribute());
      }

      String tblName = xattr.getTable();
      Object alias = partition.getRunTimeTable(tblName, true);

      if(alias != null) {
         sql.addTable(tblName, alias);
      }
      else {
         sql.addTable(tblName);
      }

      String colName = xattr.getColumn();
      return new XExpression(tblName + "." + colName, XExpression.FIELD);
   }

   /**
    * Convert a DataRef to an XExpression.
    */
   private XExpression columnToExpression(DataRef dref) {
      String tblName = dref.getEntity();
      String colName = dref.getAttribute();
      String name = tblName == null ? colName : tblName + "." + colName;
      return new XExpression(name, XExpression.FIELD);
   }

   /**
    * Get an XExpression. If the value is a DataRef, a field is created.
    * Otherwise the value is added to the VariableTable and a variable
    * expression is returned.
    */
   protected XExpression getExpression(Condition con, Object val,
                                       VariableTable vars)
   {
      return getExpression(con, val, vars, false);
   }

   /**
    * Get an XExpression. If the value is a DataRef, a field is created.
    * Otherwise the value is added to the VariableTable and a variable
    * expression is returned.
    */
   protected XExpression getExpression(Condition con, Object val,
      VariableTable vars, boolean forCondition)
   {
      // Bug #84665: the database types a "?" from the column, so a fractional value bound
      // against an integer column is narrowed to the column type (Derby and HSQLDB turn
      // 4.5 into 4, so "col >= ?" selects the rows of "col >= 4"). Compare against the
      // value as a numeric literal instead, which is evaluated in double space.
      if(con != null && !(val instanceof DataRef) && isFractionalLiteralValue(con, val)) {
         return new XExpression(new BigDecimal(val.toString().trim()).toPlainString(),
                                XExpression.EXPRESSION);
      }

      return getExpression(val, vars, forCondition);
   }

   /**
    * Get an XExpression. If the value is a DataRef, a field is created.
    * Otherwise the value is added to the VariableTable and a variable
    * expression is returned.
    */
   protected XExpression getExpression(Object val, VariableTable vars) {
      return getExpression(val, vars, false);
   }

   /**
    * Get an XExpression. If the value is a DataRef, a field is created.
    * Otherwise the value is added to the VariableTable and a variable
    * expression is returned.
    */
   protected XExpression getExpression(Object val, VariableTable vars, boolean forCondition) {
      if(val instanceof DataRef) {
         return dataRefToExpression((DataRef) val);
      }
      else {
         String varname = prefix + (varcnt++);
         vars.put(varname, val);
         String expressionValue = "$(" + varname + ")";

         // for mysql sql like 'where time(expression) = $(variable)', it will do not correct filter when
         // variable is java.sql.Time
         if(forCondition && val instanceof Time && sql != null && sql.getDataSource() != null &&
            sql.getDataSource().getDatabaseType() == JDBCDataSource.JDBC_MYSQL)
         {
            return new XExpression("time(" + expressionValue + ")", XExpression.EXPRESSION);
         }

         // the SQL Server driver sends a java.sql.Time parameter as a datetime (the default
         // sendTimeAsDatetime=true), and SQL Server rejects 'time column = datetime' ("The data
         // types time and datetime are incompatible"). Cast the parameter back to time. It is
         // needed by every operator (=, in, between, <, >, ...), so it is not limited to
         // forCondition, which is only set for '=' (bug #82475)
         if(val instanceof Time && sql != null && sql.getDataSource() != null &&
            sql.getDataSource().getDatabaseType() == JDBCDataSource.JDBC_SQLSERVER)
         {
            return new XExpression("CAST(" + expressionValue + " AS TIME)", XExpression.EXPRESSION);
         }

         return new XExpression(expressionValue, XExpression.EXPRESSION);
      }
   }

   /**
    * Check if a condition value is a fraction that must be written into the SQL as a numeric
    * literal, because the database would type a "?" bound for it as an integer (Bug #84665).
    * By default that is so for a condition of an integral type.
    */
   protected boolean isFractionalLiteralValue(Condition cond, Object value) {
      return Condition.getFractionalIntegralValue(cond.getType(), value) != null;
   }

   /**
    * Check if an array of values holds a fraction that must be written as a literal.
    */
   private boolean hasFractionalValue(Condition cond, Object[] items) {
      return Arrays.stream(items).anyMatch(item -> isFractionalLiteralValue(cond, item));
   }

   /**
    * Get the pattern operand of starting with, contains and like. The operand is spliced into
    * a quoted literal, so a SQL Server Time value must stay the raw placeholder (a CAST would
    * end up in the literal text) (bug #82568).
    */
   private XExpression getLikeExpression(Condition cond, VariableTable vars) {
      Object val = cond.getValue(0);

      if(isSqlServerTime(val)) {
         String varname = prefix + (varcnt++);
         vars.put(varname, val);
         return new XExpression("$(" + varname + ")", XExpression.EXPRESSION);
      }

      return getExpression(cond, val, vars);
   }

   /**
    * Check if the value is a Time (or an array holding one) on a SQL Server data source, which
    * is the case that needs CAST(? AS TIME).
    */
   private boolean isSqlServerTime(Object val) {
      if(sql == null || sql.getDataSource() == null ||
         sql.getDataSource().getDatabaseType() != JDBCDataSource.JDBC_SQLSERVER)
      {
         return false;
      }

      if(val instanceof Object[]) {
         for(Object item : (Object[]) val) {
            if(item instanceof Time) {
               return true;
            }
         }

         return false;
      }

      return val instanceof Time;
   }

   /**
    * Get an strip quotes string. Strip the quotes of a string value.
    * @param sqlTypes use the sqlTypes to strip the quotes.
    * @param value the value to be striped.
    * @return the value striped quotes.
    */
   protected String getStripQuotesString(SQLTypes sqlTypes, Object value) {
      return sqlTypes.stripQuotes(value);
   }

   /**
    * Create XFilterNode.
    * The logical model and partition should be supplied if the query is
    * from a data model binding. Otherwise they can be passed in as null.
    */
   protected XFilterNode createCondNode(Condition cond, XExpression field,
                                        VariableTable vars) {
      XFilterNode condnode;
      SQLTypes sqlTypes = SQLTypes.getSQLTypes(sql.getDataSource());
      List values = cond.getValues();

      for(int i = 0; i < cond.getValueCount(); i++) {
         Object val = values.get(i);

         if((val instanceof String) &&
            val.equals(XConstants.CONDITION_NULL_VALUE))
         {
            cond.setOperation(XCondition.NULL);
         }
         else if((val instanceof String) &&
            val.equals(XConstants.CONDITION_EMPTY_STRING))
         {
            cond.setValue(i, "");
         }
         else if((val instanceof String) &&
            val.equals(XConstants.CONDITION_NULL_STRING))
         {
            cond.setValue(i, "null");
         }
         else if(val instanceof Object[]) {
            Object[] objs = (Object[]) val;

            if(objs.length == 1) {
               if(XConstants.CONDITION_NULL_VALUE.equals(objs[0])) {
                  cond.setOperation(XCondition.NULL);
                  break;
               }
               else if(XConstants.CONDITION_EMPTY_STRING.equals(objs[0])) {
                  objs[0] = "";
               }
               else if(XConstants.CONDITION_NULL_STRING.equals(objs[0]))
               {
                  objs[0] = "null";
               }
            }

            for(int j = 0; j < objs.length && objs.length > 1; j++) {
               if(XConstants.CONDITION_NULL_VALUE.equals(objs[j]) ||
                  XConstants.CONDITION_EMPTY_STRING.equals(objs[j]))
               {
                  LOG.warn(
                     "Ignore the NULL_VALUE or EMPTY_STRING condition");
               }
            }
         }
      }

      int condOp = cond.getOperation();

      // Bug #82491: a like, starting with or contains value that is not a number (e.g. 2%)
      // matches no row of a numeric column (it was sent as LIKE '0'). Compare the column with
      // itself, as for an inexact integer value below: "col <> col" matches no row, and its
      // negation matches every non-null row, as in memory and in the mv.
      if((condOp == XCondition.LIKE || condOp == XCondition.STARTING_WITH ||
         condOp == XCondition.CONTAINS) && cond.getValueCount() > 0 &&
         cond.isNonNumericPatternValue(values.get(0)))
      {
         condnode = new XBinaryCondition(field, field, "<>");
         condnode.setIsNot(cond.isNegated());
         return condnode;
      }

      // Bug #83269: text that is not a number (e.g. abc from a text input variable) matches no
      // row of a numeric column. It was bound as the default value 0, which matches the rows
      // holding 0. Same as above: "col <> col", negated it matches every non-null row.
      if(cond.isNonNumericComparison()) {
         condnode = new XBinaryCondition(field, field, "<>");
         condnode.setIsNot(cond.isNegated());
         return condnode;
      }

      // Bug #82476: an Oracle DATE holds a time of day, but a date condition compares by day in
      // memory, so push the same day ranges (no TRUNC(col), keep the index usable)
      XFilterNode dayRange = createOracleDayRangeNode(cond, field, vars, condOp);

      if(dayRange != null) {
         dayRange.setIsNot(cond.isNegated());
         return dayRange;
      }

      // Bug #83008: the left side of the comparison, see toDoubleField
      XExpression lhs = toDoubleField(cond, field, condOp);

      // Bug #83008 (MySQL, MariaDB): the plain comparison is kept as one branch, and the one on
      // the text of the expression is added as another, with its own bind values. Negated, the
      // set excludes a row that either branch matches.
      // Bug #84132 (Oracle): the plain branch is bound as a decimal, so that a BINARY_FLOAT
      // expression (which the cast widens, 0.1f -> 0.10000000149011612) still matches
      if(lhs != field && isCastAlongsidePlain() && !isStrictCastOnly(cond, condOp)) {
         boolean decimalBind = isPlainBranchBoundAsDecimal();
         XSet either = new XSet(XSet.OR);
         either.addChild(createCompareNode(cond, field, field, vars, condOp, decimalBind));
         either.addChild(createCompareNode(cond, field, lhs, vars, condOp, false));
         either.setIsNot(cond.isNegated());
         return either;
      }

      condnode = createCompareNode(cond, field, lhs, vars, condOp, false);
      condnode.setIsNot(cond.isNegated());
      return condnode;
   }

   /**
    * Create the node of the comparison operators of a condition.
    * @param field the field of the condition.
    * @param lhs the left side of the comparison: the field, or its copy cast to double.
    * @param decimalBind true to bind a Double as the decimal of its text (see
    *                    {@link #toDecimalOfText(Object)}).
    */
   private XFilterNode createCompareNode(Condition cond, XExpression field, XExpression lhs,
                                         VariableTable vars, int condOp, boolean decimalBind)
   {
      XFilterNode condnode;
      SQLTypes sqlTypes = SQLTypes.getSQLTypes(sql.getDataSource());
      List values = cond.getValues();

      switch(condOp) {
      case XCondition.ONE_OF:
         StringBuilder value = new StringBuilder();
         value.append('(');

         int itemCount = 0;
         boolean dropBlank = isOracleNegatedStringOneOf(cond);
         boolean dropped = false;

         for(int j = 0; j < cond.getValueCount(); j++) {
            // bug #83269: text that is not a number matches nothing, it is left out
            if(cond.isNonNumericOneOfValue(values.get(j))) {
               continue;
            }

            // lhs: the field, or its copy cast to double (Bug #83922)
            // bug #84132: a VARCHAR column typed Double compares with the text, as "=" does
            Object item = bind(lhs, fixOneOfValue(field, cond.getComparisonValue(j)), decimalBind);

            // Bug #83755: Oracle binds '' as NULL, and "not col in (..., NULL)" is never true, so
            // the negated list kept no row, while in memory it keeps the non-null rows that are
            // not in the list. No stored value equals '' on Oracle, so leave '' out of the
            // pushed list (only the pushed text, the condition's values are not changed). An
            // emptied list is "col <> col", negated it keeps every non-null row (SQLHelper).
            if(dropBlank) {
               if("".equals(item)) {
                  dropped = true;
                  continue;
               }

               if(item instanceof Object[] arr) {
                  Object[] kept = removeBlank(arr);
                  dropped |= kept.length < arr.length;

                  if(kept.length == 0) {
                     continue;
                  }

                  item = kept;
               }
            }

            // an array whose values all are such text
            if(item instanceof Object[] && ((Object[]) item).length == 0 &&
               cond.getValueCount() > 1)
            {
               continue;
            }

            if(itemCount++ > 0) {
               value.append(',');
            }

            // a multi-value variable of Time values arrives as an array that VarSQL expands to
            // "?, ?", which the SQL Server driver binds as datetimes. Cast every element (bug
            // #82568). Also split an array holding a fractional value on an integral column,
            // which must not be bound (Bug #84665)
            boolean fraction = item instanceof Object[] &&
               hasFractionalValue(cond, (Object[]) item);

            if(fraction || item instanceof Object[] && isSqlServerTime((Object[]) item)) {
               Object[] items = (Object[]) item;

               for(int k = 0; k < items.length; k++) {
                  if(k > 0) {
                     value.append(',');
                  }

                  // a variable that is null would drop the whole condition (XUtil.isNullParam),
                  // so write a null element as a SQL null, which compares as the bound one does.
                  // NULLIF because a bare NULL in an IN list fails on Derby
                  if(fraction && items[k] == null) {
                     value.append("nullif(1,1)");
                  }
                  else {
                     value.append(getExpression(cond, items[k], vars));
                  }
               }
            }
            else {
               value.append(getExpression(cond, item, vars));
            }
         }

         value.append(')');

         // the list was only '': OracleSQLHelper does not turn an empty "in ()" into a false
         // condition (SQLHelper does), so push "col <> col" as for the cases above
         if(dropped && itemCount == 0) {
            condnode = new XBinaryCondition(field, field, "<>");
            break;
         }

         condnode = new XBinaryCondition(
            lhs, new XExpression(value.toString(), XExpression.EXPRESSION),
            "IN");
         break;
      case XCondition.BETWEEN:
         condnode = new XTrinaryCondition(lhs,
                                          getExpression(cond, bind(lhs, cond.getComparisonValue(0), decimalBind), vars),
                                          getExpression(cond, bind(lhs, cond.getComparisonValue(1), decimalBind), vars),
                                          "BETWEEN");
         break;
      case XCondition.STARTING_WITH:
         XExpression xexpression = getLikeExpression(cond, vars);
         String startEscape = escapeLikeVariable(xexpression, vars, false);
         String startStr = getStripQuotesString(sqlTypes, xexpression.getValue());
         condnode = new XBinaryCondition(
            field,
            new XExpression("'" + startStr + "%'" + startEscape, XExpression.EXPRESSION),
            "LIKE");
         break;
      case XCondition.CONTAINS:
         XExpression containsExpression = getLikeExpression(cond, vars);
         String containsEscape = escapeLikeVariable(containsExpression, vars, false);
         String containsStr = getStripQuotesString(sqlTypes, containsExpression.getValue());
         condnode = new XBinaryCondition(
            field,
            new XExpression("'%" + containsStr + "%'" + containsEscape,
                            XExpression.EXPRESSION),
            "LIKE");
         break;
      case XCondition.LIKE:
         XExpression likeExpression = getLikeExpression(cond, vars);
         String likeEscape = escapeLikeVariable(likeExpression, vars, true);
         translateLikeWildcards(likeExpression, vars);
         String likeStr = getStripQuotesString(sqlTypes, likeExpression.getValue());
         condnode = new XBinaryCondition(
            field,
            new XExpression("'" + likeStr + (isSqlServerTime(cond.getValue(0)) ? "%" : "") + "'" +
                            likeEscape, XExpression.EXPRESSION),
            "LIKE");
         break;
      case XCondition.NULL:
         condnode = new XUnaryCondition(field, "IS NULL");
         break;
      case XCondition.LESS_THAN:
         condnode = new XBinaryCondition(lhs,
                                         getExpression(cond, bind(lhs, cond.getComparisonValue(0), decimalBind), vars),
                                         cond.isEqual() ? "<=" : "<");
         break;
      case XCondition.GREATER_THAN:
         condnode = new XBinaryCondition(lhs,
                                         getExpression(cond, bind(lhs, cond.getComparisonValue(0), decimalBind), vars),
                                         cond.isEqual() ? ">=" : ">");
         break;
      default: // EQUAL_TO
         Object condValue = cond.getComparisonValue(0);

         // a number that is not exactly an int (out of the int range, or fractional) can
         // never equal an INTEGER column value. It can't be bound as is (the database may
         // reject it, e.g. Derby 22003), nor narrowed (4294967297 would become 1 and match
         // the wrong row, bug #82099), nor bound as null (a condition with a null parameter
         // is dropped). Compare the column with itself instead: "col <> col" matches no row,
         // and its negation matches every non-null row, like "<>" with any other value.
         if(isInexactIntegerValue(field, condValue)) {
            condnode = new XBinaryCondition(field, field, "<>");
            break;
         }

         condValue = bind(lhs, fixConditionValue(field, condValue), decimalBind);
         condnode = new XBinaryCondition(lhs, getExpression(cond, condValue, vars, true), "=");
         break;
      }

      return condnode;
   }

   /**
    * Bug #82476: in memory a date condition whose values are java.sql.Date compares by day
    * (DateComparer). An Oracle DATE column can hold a time of day, so comparing it with the
    * bound midnight value is exact and disagrees for '=', 'one of', '<=', '>' and 'between'.
    * Those operators are pushed as day ranges: '=' is "c >= D and c < D+1", '<=' is
    * "c < D+1", '>' is "c >= D+1", 'between' is "c >= D1 and c < D2+1" and 'one of' is an OR
    * of the ranges of its days (adjacent days merged). '<' and '>=' already agree.
    * Only a date typed condition on an Oracle data source whose values are all plain
    * java.sql.Date at local midnight is changed; anything else (Timestamp, a Date with a time
    * of day such as a builtin 'to date' end, other dialects) returns null, i.e. keeps the
    * exact comparison.
    *
    * @return the node (not negated yet), or null if the condition is not rewritten.
    */
   private XFilterNode createOracleDayRangeNode(Condition cond, XExpression field,
                                                VariableTable vars, int condOp)
   {
      if(sql == null || sql.getDataSource() == null ||
         sql.getDataSource().getDatabaseType() != JDBCDataSource.JDBC_ORACLE ||
         !inetsoft.uql.schema.XSchema.DATE.equals(cond.getType()))
      {
         return null;
      }

      boolean oneOf = condOp == XCondition.ONE_OF;
      boolean between = condOp == XCondition.BETWEEN;

      if(!oneOf && !between && condOp != XCondition.EQUAL_TO &&
         !(condOp == XCondition.LESS_THAN && cond.isEqual()) &&
         !(condOp == XCondition.GREATER_THAN && !cond.isEqual()))
      {
         return null;
      }

      List<Object> raw = new ArrayList<>();

      for(int i = 0; i < cond.getValueCount(); i++) {
         Object val = cond.getValue(i);

         if(oneOf && val instanceof Object[]) {
            raw.addAll(Arrays.asList((Object[]) val));
         }
         else {
            raw.add(val);
         }
      }

      if(raw.isEmpty() || between && raw.size() != 2 || !oneOf && !between && raw.size() != 1) {
         return null;
      }

      TreeSet<java.time.LocalDate> days = new TreeSet<>();
      java.time.ZoneId zone = java.time.ZoneId.systemDefault();

      for(Object val : raw) {
         if(val == null || val.getClass() != java.sql.Date.class) {
            return null;
         }

         java.sql.Date date = (java.sql.Date) val;
         java.time.LocalDate day = date.toLocalDate();

         if(date.getTime() != day.atStartOfDay(zone).toInstant().toEpochMilli()) {
            return null;
         }

         days.add(day);
      }

      if(oneOf) {
         List<XFilterNode> ranges = new ArrayList<>();
         java.time.LocalDate start = null;
         java.time.LocalDate end = null;

         for(java.time.LocalDate day : days) {
            if(start != null && day.equals(end.plusDays(1))) {
               end = day;
               continue;
            }

            if(start != null) {
               ranges.add(createDayRange(cond, field, start, end, vars));
            }

            start = day;
            end = day;
         }

         ranges.add(createDayRange(cond, field, start, end, vars));

         if(ranges.size() == 1) {
            return ranges.get(0);
         }

         XSet set = new XSet(XSet.OR);
         ranges.forEach(set::addChild);
         return set;
      }

      java.time.LocalDate first = ((java.sql.Date) raw.get(0)).toLocalDate();

      switch(condOp) {
      case XCondition.LESS_THAN:
         return new XBinaryCondition(
            field, getExpression(cond, java.sql.Date.valueOf(first.plusDays(1)), vars), "<");
      case XCondition.GREATER_THAN:
         return new XBinaryCondition(
            field, getExpression(cond, java.sql.Date.valueOf(first.plusDays(1)), vars), ">=");
      case XCondition.BETWEEN:
         return createDayRange(cond, field, first, ((java.sql.Date) raw.get(1)).toLocalDate(), vars);
      default:
         return createDayRange(cond, field, first, first, vars);
      }
   }

   /**
    * Create "field >= first and field < last + 1 day".
    */
   private XFilterNode createDayRange(Condition cond, XExpression field,
                                      java.time.LocalDate first,
                                      java.time.LocalDate last, VariableTable vars)
   {
      XSet set = new XSet(XSet.AND);
      set.addChild(new XBinaryCondition(
         field, getExpression(cond, java.sql.Date.valueOf(first), vars), ">="));
      set.addChild(new XBinaryCondition(
         field, getExpression(cond, java.sql.Date.valueOf(last.plusDays(1)), vars), "<"));
      return set;
   }

   /**
    * The in-memory LIKE (Condition.getLikePattern) treats '?' as a single-character wildcard,
    * like '_'. SQL LIKE only knows '_', so the '?' of a string value is translated to '_'
    * in the variable table (the same technique as escapeLikeVariable) to select the same
    * rows. Column expressions, non-string values and SQL expressions are left unchanged.
    */
   private void translateLikeWildcards(XExpression expression, VariableTable vars) {
      Object text = expression.getValue();

      if(!(text instanceof String) || !XExpression.EXPRESSION.equals(expression.getType())) {
         return;
      }

      String placeholder = (String) text;

      if(!placeholder.startsWith("$(") || !placeholder.endsWith(")")) {
         return;
      }

      String name = placeholder.substring(2, placeholder.length() - 1);
      Object value;

      try {
         value = vars.get(name);
      }
      catch(Exception ex) {
         return;
      }

      if(value instanceof String && ((String) value).indexOf('?') >= 0) {
         vars.put(name, ((String) value).replace('?', '_'));
      }
   }

   /**
    * Make a contains / starting with value match literally. The value is a variable that
    * VarSQL splices into the quoted pattern later, so it is replaced in the variable table
    * by its LIKE-escaped form (%, _ and the escape character, plus [ on SQL Server), and
    * the dialect's escape clause ({@link SQLHelper#getLikeEscapeClause(char)}, empty for
    * ClickHouse, whose LIKE escape is a built-in backslash) is returned for the caller to
    * append to the pattern.
    * Returns an empty string and leaves the value as is when the data source's dialect has
    * no LIKE escape character, or when the value is not a string variable (an inline
    * literal or a SQL expression), so the generated SQL is unchanged there.
    * <p>
    * A like condition value ({@code pattern} is true) keeps % and _ as wildcards and is
    * escaped only where the in-memory LIKE would match literally what the database would
    * not (the escape character, a backslash, [ on SQL Server, see
    * {@link SQLHelper#isLikePatternEscapeNeeded(String)}); a value without such a character
    * is left as is and gets no escape clause (Bug #82271).
    */
   private String escapeLikeVariable(XExpression expression, VariableTable vars,
                                     boolean pattern)
   {
      Object text = expression.getValue();

      if(sql == null || !(text instanceof String) ||
         !XExpression.EXPRESSION.equals(expression.getType()))
      {
         return "";
      }

      String placeholder = (String) text;

      if(!placeholder.startsWith("$(") || !placeholder.endsWith(")")) {
         return "";
      }

      String name = placeholder.substring(2, placeholder.length() - 1);
      Object value;

      try {
         value = vars.get(name);
      }
      catch(Exception ex) {
         return "";
      }

      if(!(value instanceof String)) {
         return "";
      }

      SQLHelper helper = SQLHelper.getSQLHelper(
         SQLHelper.getProductName(sql.getDataSource(), true));
      Character esc = helper.getLikeEscapeChar();

      if(esc == null) {
         return "";
      }

      if(pattern) {
         if(!helper.isLikePatternEscapeNeeded((String) value)) {
            return "";
         }

         vars.put(name, helper.escapeLikePattern((String) value));
      }
      else {
         vars.put(name, helper.escapeLikeValue((String) value));
      }

      return helper.getLikeEscapeClause(esc);
   }

   private Object bind(XExpression lhs, Object condValue, boolean decimalBind) {
      Object value = toBindValue(lhs, condValue);
      return decimalBind ? toDecimalOfText(value) : value;
   }

   /**
    * Bug #84132: the value of an item of "one of" for a VARCHAR column. The column holds text,
    * and PostgreSQL has no operator between text and double precision ("character varying =
    * double precision"), so a number is bound as text, as "=" does (fixConditionValue). Only a
    * VARCHAR column is touched, and the elements of a multi-value variable one by one. The
    * range operators are not converted: text compares as text ("zip &lt; '3'" selects 12345),
    * which is wrong for a number.
    */
   private Object fixOneOfValue(XExpression field, Object condValue) {
      if(field == null || !field.isSqlTypeSet() || field.getSqlType() != Types.VARCHAR) {
         return condValue;
      }

      if(condValue instanceof Object[] arr) {
         Object[] fixed = new Object[arr.length];

         for(int i = 0; i < arr.length; i++) {
            fixed[i] = fixConditionValue(field, arr[i]);
         }

         return fixed;
      }

      return fixConditionValue(field, condValue);
   }

   /**
    * Bug #84132: Oracle compares a BINARY_FLOAT with a double parameter as the widened float
    * (0.1f is 0.10000000149011612, never the double 0.1), but with a NUMBER parameter as the
    * nearest float, so the plain branch of the comparison binds the decimal of the text of a
    * Double. A value that is not a finite Double (an exact BigDecimal of 2^53 or more, a Float
    * already converted...) is left alone. The elements of an array are converted into a new
    * array.
    */
   private static Object toDecimalOfText(Object value) {
      if(value instanceof Double d) {
         return d.isNaN() || d.isInfinite() ? value : new BigDecimal(d.toString());
      }

      if(value instanceof Object[] arr) {
         Object[] converted = null;

         for(int i = 0; i < arr.length; i++) {
            Object val = toDecimalOfText(arr[i]);

            if(val != arr[i]) {
               if(converted == null) {
                  converted = Arrays.copyOf(arr, arr.length, Object[].class);
               }

               converted[i] = val;
            }
         }

         return converted == null ? value : converted;
      }

      return value;
   }

   /**
    * Check if the comparison is a strict "&lt;" or "&gt;" on a database whose plain branch is
    * bound as a decimal (Oracle). The OR could not make it exclude the cell, and the plain branch
    * alone would regress a high-scale DECIMAL expression (bug #83008), so it keeps the cast only.
    */
   private boolean isStrictCastOnly(Condition cond, int condOp) {
      return (condOp == XCondition.LESS_THAN || condOp == XCondition.GREATER_THAN) &&
         !cond.isEqual() && isPlainBranchBoundAsDecimal();
   }

   private boolean isPlainBranchBoundAsDecimal() {
      if(isDb2() || sql == null || sql.getDataSource() == null) {
         return false;
      }

      return SQLHelper.getSQLHelper(SQLHelper.getProductName(sql.getDataSource(), true))
         .isCastToDoublePlainBoundAsDecimal();
   }

   /**
    * Bug #83055: DB2 types an expression built only on REAL columns (e.g. real_col * 1) as a
    * double that holds the widened REAL values, so a Float value compared with it must be bound
    * as the widened double (0.1f -> 0.10000000149011612), not as the decimal 0.1. Other
    * databases and fields are handled by {@link #toDecimalValue(XExpression, Object)}.
    */
   private Object toBindValue(XExpression field, Object condValue) {
      if(field != null && !field.isSqlTypeSet() && field.isFloatAsReal() && isDb2()) {
         return widenFloats(condValue);
      }

      // Bug #83922: an aggregate output cast to double (see toDoubleField) is compared with the
      // Double itself, not with the exact decimal of a Double of 2^53 or more
      if(field != null && field.isCastToDouble() && field.isAggregateOutput()) {
         return condValue;
      }

      // Bug #82976: PostgreSQL compares a double parameter with the widened real of a REAL
      // aggregate, so the Double of the selection list never matches; bind the Float it is the text of.
      if(field != null && field.isSqlTypeSet() && field.getSqlType() == Types.REAL && isPostgreSql()) {
         return toRealValues(condValue);
      }

      // bug #83027: DB2 converts a DOUBLE column to DECFLOAT(16) when it is compared with a decimal
      // parameter, so the exact decimal of a double of 17 or more digits never matches
      return toDecimalValue(field, condValue, isDb2() ? DB2_MAX_EXACT_BIG : MAX_EXACT_BIG);
   }

   /**
    * Bug #83008: DB2 types the parameter markers of "expr between ? and ?" from expr and
    * converts the bound double to that type. A worksheet expression column of type double can
    * be a high-scale decimal on the database side (e.g. DECIMAL(12,4) / 3 is DECIMAL(31,23)),
    * and then the double of a value of the chart (0.3333333333333333) never equals it, so
    * brushing a bar or showing its details selected no row. For such an expression and a Double
    * value the expression is cast to DOUBLE, so that the comparison is made in double space,
    * as in memory, and the bound is kept exact. This is done for DB2, Derby, H2 and Oracle (the
    * cast form is the SQLHelper's, see SQLHelper#castToDoubleSql); PostgreSQL and SQL Server
    * compare in double space already. MySQL and MariaDB keep one more, truncated digit of a
    * DECIMAL division in a condition than the select list shows (0.333333333 and 0.33333333), so
    * the double of the cell equals neither the expression nor its double; there the expression
    * is compared as the double of its text, as an OR branch next to the plain comparison (which
    * still matches an expression typed double, e.g. a FLOAT), for =, between, one of, <= and
    * >=. On DB2 the cast goes through DECFLOAT(34) because
    * DB2 11.x converts a DECIMAL straight to DOUBLE inexactly (the result can be one ulp off
    * the nearest double); the exact DECFLOAT intermediate makes it correctly rounded. A column with a sql type, a BigDecimal (the
    * exact decimal of a decimal cell), a Float and the other databases are not changed.
    *
    * Bug #85425: a column of a free SQL query typed double (compareLongDoubleAsDouble, see
    * XExpression#isCompareLongDoubleAsDouble) is cast the same way, but only for a Double of 16
    * or more significant digits; a shorter Double keeps the plain, index-friendly comparison.
    *
    * @return the expression to compare, the field itself if it is not cast.
    */
   private XExpression toDoubleField(Condition cond, XExpression field, int condOp) {
      // compareAsDouble is set only for a column that is a worksheet expression, whether the
      // field is the expression text or a qualified field of a table derived from it, and for
      // the output of a mirrored aggregate (Bug #83922). Bug #85425: a free SQL query column
      // typed double is marked by compareLongDoubleAsDouble instead and is cast only for a
      // Double of 16 or more significant digits
      boolean longOnly = field != null && !field.isCompareAsDouble() &&
         field.isCompareLongDoubleAsDouble();

      if(field == null || !(field.isCompareAsDouble() || longOnly) || !isCastToDoubleDatabase() ||
         field.isSqlTypeSet() ||
         XExpression.SUBQUERY.equals(field.getType()) || XExpression.VALUE.equals(field.getType()))
      {
         return field;
      }

      switch(condOp) {
      case XCondition.ONE_OF:
      case XCondition.BETWEEN:
      case XCondition.EQUAL_TO:
         break;
      case XCondition.LESS_THAN:
      case XCondition.GREATER_THAN:
         // MySQL and MariaDB (the cast is an OR branch there): only the boundary of "<=" and
         // ">=" can be the cell itself and be missed. A strict "<" or ">" is the plain
         // comparison as before, without the cost of the cast; an OR branch could not make it
         // exclude the cell
         if(isCastAlongsidePlain() && !cond.isEqual() && !isPlainBranchBoundAsDecimal()) {
            return field;
         }

         break;
      default:
         return field;
      }

      boolean hasDouble = false;
      boolean hasLongDouble = false;
      // Bug #83922: a Double of 2^53 or more on an aggregate output is the rounded double of a
      // fractional decimal (a whole decimal of that size is kept exact as a BigDecimal), so it
      // is compared in double space too, see toBindValue
      boolean bigAsDouble = field.isAggregateOutput();

      for(int i = 0; i < cond.getValueCount(); i++) {
         Object val = cond.getComparisonValue(i);

         if(val instanceof Object[] arr) {
            for(Object item : arr) {
               if(isExactBigDouble(item) && !bigAsDouble) {
                  return field;
               }
               else if(item instanceof Double) {
                  hasDouble = true;
                  hasLongDouble = hasLongDouble || isLongDouble(item);
               }
               else if(item != null) {
                  return field;
               }
            }
         }
         else if(isExactBigDouble(val) && !bigAsDouble) {
            // bug #83027: a Double of 2^53 or more is bound as its exact decimal, see
            // toDecimalValue; a cast of the expression to double would compare 2^53+1 equal to it
            return field;
         }
         else if(val instanceof Double) {
            hasDouble = true;
            hasLongDouble = hasLongDouble || isLongDouble(val);
         }
         else if(val != null) {
            // one value that is not a Double (a BigDecimal, a Float, a String...) keeps the
            // exact comparison
            return field;
         }
      }

      if(!hasDouble || (longOnly && !hasLongDouble)) {
         return field;
      }

      // a copy, the field is also the one the values are bound by. SQLHelper wraps the field text
      // it builds (a qualified alias, quoted) in the cast
      XExpression cast = (XExpression) field.clone();
      cast.setCastToDouble(true);
      return cast;
   }

   private boolean isPostgreSql() {
      return sql != null && sql.getDataSource() != null &&
         sql.getDataSource().getDatabaseType() == JDBCDataSource.JDBC_POSTGRESQL;
   }

   /**
    * Check if the database compares a Double with a decimal expression in decimal space and has a
    * verified cast to double: DB2, Derby, H2 and Oracle, and MySQL and MariaDB (where the cast is
    * the text of the value, added to the plain comparison as an OR branch). PostgreSQL and SQL
    * Server compare in double space.
    */
   private boolean isCastToDoubleDatabase() {
      if(isDb2()) {
         return true;
      }

      if(sql == null || sql.getDataSource() == null) {
         return false;
      }

      return SQLHelper.getSQLHelper(SQLHelper.getProductName(sql.getDataSource(), true))
         .isCastToDoubleSupported();
   }

   /**
    * Check if the cast to double is an OR branch next to the plain comparison, see
    * {@link SQLHelper#isCastToDoubleAlongsidePlain()}: MySQL, MariaDB and Oracle (bug #84132).
    */
   private boolean isCastAlongsidePlain() {
      if(isDb2() || sql == null || sql.getDataSource() == null) {
         return false;
      }

      return SQLHelper.getSQLHelper(SQLHelper.getProductName(sql.getDataSource(), true))
         .isCastToDoubleAlongsidePlain();
   }

   private boolean isDb2() {
      return sql != null && sql.getDataSource() != null &&
         sql.getDataSource().getDatabaseType() == JDBCDataSource.JDBC_DB2;
   }

   private static Object widenFloats(Object condValue) {
      if(condValue instanceof Float f) {
         return (double) f;
      }

      if(condValue instanceof Object[] arr) {
         Object[] widened = null;

         for(int i = 0; i < arr.length; i++) {
            if(arr[i] instanceof Float f) {
               if(widened == null) {
                  // a new Object[], a Float[] can't hold a Double
                  widened = Arrays.copyOf(arr, arr.length, Object[].class);
               }

               widened[i] = (double) f;
            }
         }

         return widened == null ? condValue : widened;
      }

      return condValue;
   }

   /**
    * A Float condition value (e.g. from a Float variable) bound as is is sent as a REAL,
    * 0.15f = 0.15000000596..., which some databases (e.g. Derby) then compare at that
    * precision and so never match a DECIMAL 0.15. Bind it as the decimal the user typed
    * when the field is a DECIMAL, NUMERIC, DOUBLE or FLOAT (double precision) column
    * (bug #82410). A REAL field is left alone. A field without a known sql type (an
    * expression) is converted only when it is marked with XExpression.setFloatAsDecimal().
    * The elements of an array (a multi-value variable of one of) are converted into a new
    * array, the condition's own value is not changed.
    */
   static Object toDecimalValue(XExpression field, Object condValue) {
      return toDecimalValue(field, condValue, MAX_EXACT_BIG);
   }

   static Object toDecimalValue(XExpression field, Object condValue, double maxAbs) {
      if(field == null) {
         return condValue;
      }

      if(!field.isSqlTypeSet()) {
         // bug #83027: a worksheet expression column has no sql type, and its decimal values of
         // 2^53 or more are compared by the database as doubles with a Double parameter (SQL
         // Server, MySQL) or after the #83008 cast (Oracle, Derby, DB2), so 2^53 also selects
         // 2^53+1. Bind the exact decimal of such a Double instead.
         condValue = toExactBigValues(condValue, maxAbs);
         return field.isFloatAsDecimal() ? toDecimalValues(condValue) : condValue;
      }

      switch(field.getSqlType()) {
      case Types.DECIMAL:
      case Types.NUMERIC:
         // bug #83027: a Double of 2^53 or more (a selection item or tree node written as
         // exponent text) is compared by the database as a double with a decimal column, so
         // it also selects the neighbours that round to it; bind its exact decimal instead. A
         // column declared DECIMAL/NUMERIC is never converted to DECFLOAT(16) by DB2, so the
         // DB2 limit of a DOUBLE column does not apply (an exact 2^60 of DECIMAL(31,0) selected
         // no row)
         condValue = toExactBigValues(condValue, MAX_EXACT_BIG);
         break;
      case Types.DOUBLE:
      case Types.FLOAT:
         break;
      default:
         return condValue;
      }

      return toDecimalValues(condValue);
   }

   /**
    * Convert a Double of 2^53 or more to the BigDecimal of its exact value. Any other value
    * is left alone. The elements of an array are converted into a new array.
    */
   static Object toExactBigValues(Object condValue) {
      return toExactBigValues(condValue, MAX_EXACT_BIG);
   }

   private static Object toExactBigValues(Object condValue, double maxAbs) {
      if(condValue instanceof Object[] arr) {
         Object[] converted = null;

         for(int i = 0; i < arr.length; i++) {
            Object val = toExactBigValue(arr[i], maxAbs);

            if(val != arr[i]) {
               if(converted == null) {
                  converted = Arrays.copyOf(arr, arr.length, Object[].class);
               }

               converted[i] = val;
            }
         }

         return converted == null ? condValue : converted;
      }

      return toExactBigValue(condValue, maxAbs);
   }

   /**
    * Check if a value is a finite Double of 16 or more significant digits (Bug #85425), the
    * rounded rendition of a longer decimal (1/3). A Double of 15 digits or fewer is the decimal
    * itself, which the plain comparison matches.
    */
   private static boolean isLongDouble(Object value) {
      if(!(value instanceof Double d) || d.isInfinite() || d.isNaN()) {
         return false;
      }

      return new BigDecimal(d.toString()).stripTrailingZeros().precision() >= 16;
   }

   private static boolean isExactBigDouble(Object value) {
      return value instanceof Double d && !d.isInfinite() && !d.isNaN() &&
         Math.abs(d) >= 9007199254740992.0;
   }

   /**
    * The largest double bound as an exact decimal: SQL Server rejects a decimal above 38 digits
    * (a FLOAT column of 1E40 is a double, not a decimal).
    */
   private static final double MAX_EXACT_BIG = 1E38;
   static final double DB2_MAX_EXACT_BIG = 1E17;

   private static Object toExactBigValue(Object value, double maxAbs) {
      if(isExactBigDouble(value) && Math.abs((Double) value) < maxAbs) {
         Double d = (Double) value;
         // a double of this size is a whole number, its decimal has scale 0
         return new BigDecimal(d);
      }

      return value;
   }

   /**
    * A Double that is the decimal text of a Float (the value of a REAL aggregate as read from the
    * database and shown as text) is bound as that Float. PostgreSQL compares a double parameter
    * with the widened real value, which differs from the typed decimal (bug #82976). Any other
    * value is left alone.
    */
   private static Object toRealValues(Object condValue) {
      if(condValue instanceof Object[] arr) {
         Object[] converted = null;

         for(int i = 0; i < arr.length; i++) {
            Object val = toRealValue(arr[i]);

            if(val != arr[i]) {
               if(converted == null) {
                  converted = Arrays.copyOf(arr, arr.length, Object[].class);
               }

               converted[i] = val;
            }
         }

         return converted == null ? condValue : converted;
      }

      return toRealValue(condValue);
   }

   private static Object toRealValue(Object value) {
      if(value instanceof Double d && Double.isFinite(d)) {
         float f = d.floatValue();

         if(Double.valueOf(Float.toString(f)).equals(d)) {
            return f;
         }
      }

      return value;
   }

   private static Object toDecimalValues(Object condValue) {
      if(condValue instanceof Object[] arr) {
         Object[] converted = null;

         for(int i = 0; i < arr.length; i++) {
            Object val = toDecimalValue(arr[i]);

            if(val != arr[i]) {
               if(converted == null) {
                  // a new Object[], a Float[] can't hold a BigDecimal
                  converted = Arrays.copyOf(arr, arr.length, Object[].class);
               }

               converted[i] = val;
            }
         }

         return converted == null ? condValue : converted;
      }

      return toDecimalValue(condValue);
   }

   private static Object toDecimalValue(Object value) {
      BigDecimal decimal = value instanceof Float ? Condition.getFloatDecimal((Float) value) : null;
      return decimal == null ? value : decimal;
   }

   private Object fixConditionValue(XExpression field, Object condValue) {
      if(field == null || condValue == null || !field.isSqlTypeSet()) {
         return condValue;
      }

      if(!(condValue instanceof String || condValue instanceof Number || condValue instanceof Boolean)) {
         return condValue;
      }

      int sql_type = field.getSqlType();

      // boolean-typed logical model attributes are often CASE WHEN expressions with no
      // real backing column, so their reported sql type defaults to VARCHAR even though
      // the generated SQL evaluates to a number. Coercing the boolean value to a string
      // in that case produces a type mismatch against the numeric expression (e.g. Oracle
      // ORA-00932), so leave boolean values as-is rather than stringifying them. Scoped to
      // expression-backed fields only (XExpression.EXPRESSION) so a real VARCHAR column
      // filtered with a Boolean value is unaffected and keeps its existing string coercion.
      if(condValue instanceof Boolean && sql_type == Types.VARCHAR &&
         XExpression.EXPRESSION.equals(field.getType()))
      {
         return condValue;
      }

      // don't narrow a number with Number.intValue(), which truncates it to its low 32 bits
      // (4294967297 -> 1). An inexact number is handled by the caller (bug #82099).
      if(sql_type == Types.INTEGER && condValue instanceof Number) {
         Integer ival = toExactInteger((Number) condValue);
         return ival != null ? ival : condValue;
      }

      if(sql_type == Types.BOOLEAN || sql_type == Types.VARCHAR || sql_type == Types.INTEGER) {
         String sqlType = SQLTypes.getSQLTypes(null).convertToXType(sql_type);
         return CoreTool.getData(sqlType, condValue);
      }

      return condValue;
   }

   /**
    * Check if the condition value is a number that no value of the INTEGER field can equal.
    */
   private static boolean isInexactIntegerValue(XExpression field, Object condValue) {
      return field != null && field.isSqlTypeSet() && field.getSqlType() == Types.INTEGER &&
         condValue instanceof Number && toExactInteger((Number) condValue) == null;
   }

   /**
    * Convert a number to an Integer only if the conversion is exact.
    *
    * @return the Integer with the same numeric value, or null if the number is fractional,
    *         not finite or outside the int range.
    */
   private static Integer toExactInteger(Number value) {
      if(value instanceof Integer) {
         return (Integer) value;
      }

      if(value instanceof Short || value instanceof Byte) {
         return value.intValue();
      }

      try {
         if(value instanceof Long) {
            return Math.toIntExact(value.longValue());
         }

         if(value instanceof BigInteger) {
            return ((BigInteger) value).intValueExact();
         }

         if(value instanceof BigDecimal) {
            return ((BigDecimal) value).intValueExact();
         }

         double dval = value.doubleValue();

         if(Double.isFinite(dval) && dval == Math.rint(dval) &&
            dval >= Integer.MIN_VALUE && dval <= Integer.MAX_VALUE)
         {
            return (int) dval;
         }
      }
      catch(ArithmeticException ignore) {
         // fractional or out of range, no exact int
      }

      return null;
   }

   /**
    * Create XSet Item.
    */
   private XSetItem createItem(JunctionOperator item) {
      XSet result = new XSet(XSet.AND);

      if(item.getJunction() == JunctionOperator.OR) {
         result = new XSet(XSet.OR);
      }

      return new XSetItem(result, item.getLevel());
   }

   /**
    * Calculate the condition group.
    */
   private XFilterNode walk(Queue queue) {
      Stack stack = new Stack();
      Set created = new HashSet();

      while(queue.peek() != null) {
         if(stack.empty()) {
            Object obj = queue.dequeue();
            stack.push(obj);
            continue;
         }

         HierarchyItem istack = (HierarchyItem) stack.peek();
         HierarchyItem iqueue = (HierarchyItem) queue.peek();

         if(iqueue == null) {
            break;
         }
         else if(iqueue.getLevel() > istack.getLevel()) {
            Object obj = queue.dequeue();
            stack.push(obj);
         }
         else if(iqueue.getLevel() == istack.getLevel()) {
            if(iqueue instanceof XSetItem && !created.contains(iqueue)) {
               Object obj = queue.dequeue();
               stack.push(obj);
            }
            else {
               XSetItem op = (XSetItem) istack;

               if(op.getXSet().getRelation().equals(XSet.AND)) {
                  calcQueueStack(queue, stack, created);
               }
               else {
                  stack.push(queue.dequeue());
               }
            }
         }
         else {
            calcStack(queue, stack, created);
         }
      }

      while(!stack.empty() && stack.size() > 2) {
         calcStackStack(queue, stack, created);
      }

      return stack.empty() ? null : ((XFilterNodeItem) stack.pop()).getNode();
   }

   /**
    * Calculate conditions from stack and put back to stack.
    */
   private void calcStackStack(Queue queue, Stack stack, Set created) {
      XFilterNodeItem i1 = (XFilterNodeItem) stack.pop();
      XSetItem op = (XSetItem) stack.pop();
      XFilterNodeItem i2 = (XFilterNodeItem) stack.pop();
      XFilterNodeItem result = calc(i1, op, i2, queue, stack);
      created.add(result);
      stack.push(result);
   }

   /**
    * Calculate conditions from queue and stack and put to queue.
    */
   private void calcQueueStack(Queue queue, Stack stack, Set created) {
      XFilterNodeItem i2 = (XFilterNodeItem) queue.dequeue();
      XSetItem op = (XSetItem) stack.pop();
      XFilterNodeItem i1 = (XFilterNodeItem) stack.pop();
      XFilterNodeItem result = calc(i1, op, i2, queue, stack);
      created.add(result);
      queue.add(0, result);
   }

   /**
    * Calculate conditions from stack and put to queue.
    */
   private void calcStack(Queue queue, Stack stack, Set created) {
      XFilterNodeItem i2 = (XFilterNodeItem) stack.pop();
      XSetItem op = (XSetItem) stack.pop();
      XFilterNodeItem i1 = (XFilterNodeItem) stack.pop();
      XFilterNodeItem result = calc(i1, op, i2, queue, stack);
      created.add(result);
      queue.add(0, result);
   }

   /**
    * Check the result item level.
    */
   private int checkLevel(int original, Queue queue, Stack stack) {
      int lvl1 = queue.peek() == null ?
         -1 :
         ((HierarchyItem) queue.peek()).getLevel();
      int lvl2 = stack.empty() ?
         -1 :
         ((HierarchyItem) stack.peek()).getLevel();
      int lvl = Math.max(lvl1, lvl2);

      return (lvl == -1) ? original : lvl;
   }

   /**
    * Calculate two boolean values.
    */
   private XFilterNodeItem calc(XFilterNodeItem i1, XSetItem op,
                                XFilterNodeItem i2, Queue queue, Stack stack) {
      final int lvl = checkLevel(op.getLevel(), queue, stack);
      XSet set = op.getXSet();

      set.addChild(i1.getNode());
      set.addChild(i2.getNode());
      op.setLevel(lvl);

      return op;
   }

   /**
    * Recursively builds a filter node subtree from a subclause. Ensures that
    * the nodes are ordered properly. Nodes are ordered by grouping, then
    * junction operator (AND has precedence over OR). Expressions at the bottom
    * of the tree are evaluated before the expressions above them.
    *
    * @param clause a list of HierarchyItem objects that represent the clause
    *               being parsed.
    * @param currlvl the current grouping level being parsed.
    *
    * @return the filter node subtree that represents the specified clause.
    */
   private XFilterNode parseClause(HierarchyItem[] clause, int currlvl) {
      if(clause == null || clause.length == 0) {
         return null;
      }

      XFilterNode result = splitAndParseClause(clause, currlvl, XSet.OR);

      if(result != null) { // have OR's at current level
         return result;
      }
      else { // no OR's at current level
         result = splitAndParseClause(clause, currlvl, XSet.AND);

         if(result != null) { // have AND's at current level
            return result;
         }
         else { // no AND's at current level
            // @by vincentx, 2004-09-15, fix bug1095061780997
            // handles NOT AND and NOT OR.
            result = splitAndParseClause(clause, currlvl, "not and");

            if(result != null) { // have NOT AND's at current level
               return result;
            }
            else { // no NOT AND's at current level
               result = splitAndParseClause(clause, currlvl, "not or");

               if(result != null) { // have NOT OR's at current level
                  return result;
               }
               else { // no NOT OR's at current level
                  if(clause.length == 1) { // only have one item left, return it
                     return (XFilterNode)
                        ((XFilterNodeItem) clause[0]).getNode().clone();
                  }
                  else { // have more items at higher level
                     return parseClause(clause, currlvl + 1);
                  }
               }
            }
         }
      }
   }

   /**
    * Splits a clause into subclauses by the joins of the specified type at the
    * current level.
    *
    * @param clause the clause to split.
    * @param currlvl the current level being parsed.
    * @param type either XSet.OR or XSet.AND.
    *
    * @return an XFilterNode tree representing the the clause, with an XSet of
    *         the specified type at the root.
    */
   private XFilterNode splitAndParseClause(HierarchyItem[] clause, int currlvl,
                                           String type) {
      ArrayList junctions = new ArrayList();

      if(!type.startsWith("not")) { // handles AND/OR
         for(int i = 0; i < clause.length; i++) {
            if(clause[i] instanceof XSetItem &&
               ((XSetItem) clause[i]).getXSet().getRelation().equals(type) &&
               clause[i].getLevel() == currlvl &&
               !validateJunction(((XSetItem) clause[i]).toString())
               .startsWith("not"))
            {
               junctions.add(Integer.valueOf(i));
            }
         }
      }
      else if(type.endsWith("and")) { // handles NOT AND
         for(int i = 0; i < clause.length; i++) {
            if(clause[i] instanceof XSetItem &&
               clause[i].getLevel() == currlvl &&
               validateJunction(((XSetItem) clause[i]).toString()).
               endsWith("and")) {

               junctions.add(Integer.valueOf(i));
            }
         }
      }
      else if(type.endsWith("or")) { // handles NOT OR
         for(int i = 0; i < clause.length; i++) {
            if(clause[i] instanceof XSetItem &&
               clause[i].getLevel() == currlvl &&
               validateJunction(((XSetItem) clause[i]).toString())
               .endsWith("or")) {

               junctions.add(Integer.valueOf(i));
            }
         }
      }

      if(junctions.size() > 0) {
         XSet set = new XSet();

         // @by vincentx, 2004-09-15
         // set IsNot when the junctions are NOT AND or NOT OR.
         if(type.equals("not and")) {
            set.setRelation(XSet.AND);
            set.setIsNot(true);
         }
         else if(type.equals("not or")) {
            set.setRelation(XSet.OR);
            set.setIsNot(true);
         }
         else {
            set.setRelation(type);
         }

         HierarchyItem[] subclause = null;
         int startidx = 0, curridx = 0;

         for(int i = 0; i < junctions.size(); i++) {
            curridx = ((Integer) junctions.get(i)).intValue();
            subclause = new HierarchyItem[curridx - startidx];
            System.arraycopy(clause, startidx, subclause, 0, subclause.length);
            set.addChild(parseClause(subclause, currlvl));
            startidx = curridx + 1;
         }

         subclause = new HierarchyItem[clause.length - startidx];
         System.arraycopy(clause, startidx, subclause, 0, subclause.length);
         set.addChild(parseClause(subclause, currlvl));
         set.setGroup(true);
         return set;
      }

      return null;
   }

   /**
    * Remove the meaningless part from an XSetItem.
    * Note: only handles junctions.
    * e.g, ......not  and --> not  and
    */
   private String validateJunction(String junction) {
      String str = junction.trim();
      StringBuilder sb = new StringBuilder();

      for(int i = 0; i < str.length() ; i++) {
         char ch = junction.charAt(i);

         if(Character.isLetter(ch) || (ch == ' ')) {
            sb.append(ch);
         }
      }

      return sb.toString().trim();
   }

   /**
    * Check if two xsets are equal.
    */
   private boolean isEqualXSet(XSet xset1, XSet xset2) {
      if(xset1.getRelation().equals(xset2.getRelation()) &&
         xset1.isIsNot() == xset2.isIsNot())
      {
         return true;
      }

      return false;
   }

   protected transient int varcnt = 1;
   protected transient String prefix;
   private UniformSQL sql; // the query the handler is creating
   // the "= ''" items of the blank pairs pushed to Oracle (82547)
   private Set<ConditionItem> oracleBlankPartners = Collections.emptySet();
   private XLogicalModel lmodel; // the model if query is from datamodel binding
   private XPartition partition;
   private boolean replaceVariables = true;

   private static final Logger LOG =
      LoggerFactory.getLogger(ConditionListHandler.class);
}
