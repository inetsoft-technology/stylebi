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
package inetsoft.uql.jdbc;

import inetsoft.uql.util.XUtil;
import inetsoft.util.Tool;
import inetsoft.util.XMLSerializable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.PrintWriter;
import java.io.Serializable;
import java.lang.reflect.Method;
import java.sql.Types;
import java.util.Vector;

/**
 * The XExpression used to describe the expression attribute of XFilterNode.
 * There are three types of expressions: subquery, field, and other.
 * A subquery expression contains a UniformSQL as its value. A field
 * expression contains a qualified column name. An other expression
 * contains any constant value.
 *
 * @version 5.1, 9/20/2003
 * @author InetSoft Technology Corp
 */
public class XExpression implements Cloneable, Serializable, XMLSerializable {
   /**
    * Field expression type.
    */
   public static final String FIELD = "Field";
   /**
    * Subquery expression type.
    */
   public static final String SUBQUERY = "Subquery";
   /**
    * 'Expression' expression type.
    */
   public static final String EXPRESSION = "Expression";
   /**
    * 'Value' expression type.
    */
   public static final String VALUE = "Value";
   /**
    * 'Variable' expression type.
    */
   public static final String VARIABLE = "Variable";
   /**
    * XML tag of expression
    */
   public static final String XML_TAG = "expression";

   /**
    * No quote.
    */
   public static final int QUOTE_NONE = 0;

   /**
    * Double quotation marks.
    */
   public static final int QUOTE_DOUBLE = 1;
   /**
    * Single quotation marks.
    */
   public static final int QUOTE_SINGLE = 2;

   /**
    * Create an empty expression.
    */
   public XExpression() {
      super();
   }

   /**
    * Create an expression of specified type.
    */
   public XExpression(Object value, String type) {
      setValue(value, type);
   }

   /**
    * Set quote type.
    */
   public void setQuote(int quote) {
      this.quote = quote;
   }

   /**
    * Get quote type.
    */
   public int getQuote() {
      return quote;
   }

   /**
    * Get quoted value.
    */
   public String getQuotedValue() {
      if(quote == QUOTE_NONE) {
         String value = toString();

         // @by larryl, if this string is a field, need to handle special
         // characters in the table/col name. Don't apply keyword quoting here
         // since keyword quoting is database-specific and should be handled
         // by the SQL generation layer (SQLHelper). Using keyword quoting with
         // the base SQLHelper (null provider) can incorrectly quote identifiers
         // like "default" which are not keywords in some databases (e.g. Databricks).
         if(FIELD.equals(type)) {
            value = XUtil.quoteName(value, false, null);
         }

         return value;
      }
      else if(quote == QUOTE_DOUBLE || quote == QUOTE_SINGLE) {
         String q = quote == QUOTE_DOUBLE ? "\"" : "`";
         String value = toString();

         // a qualified quoted column (t."MixedCase"), only the column segment is quoted
         if(quotedColumn != null && value.endsWith("." + quotedColumn)) {
            // escape an embedded quote char by doubling it (#77661)
            return value.substring(0, value.length() - quotedColumn.length()) + q +
               quotedColumn.replace(q, q + q) + q;
         }

         // escape an embedded quote char by doubling it (#77661)
         return q + value.replace(q, q + q) + q;
      }
      else {
         throw new RuntimeException("Unsupported quote type found: " + quote);
      }
   }

   /**
    * Set the column segment, as written, of a qualified quoted identifier (t."MixedCase"),
    * which is stored without its quotes (t.MixedCase).
    * @param column the segment, or <tt>null</tt> for a bare quoted identifier.
    */
   public void setQuotedColumn(String column) {
      this.quotedColumn = column;
   }

   /**
    * Get the column segment, as written, of a qualified quoted identifier (t."MixedCase").
    * @return the segment, or <tt>null</tt> for a bare quoted identifier.
    */
   public String getQuotedColumn() {
      return quotedColumn;
   }

   /**
    * Check if this is a quoted identifier (e.g. "x y" or t."MixedCase"), which is stored
    * without its quotes.
    */
   public boolean isQuotedField() {
      return FIELD.equals(type) && quote != QUOTE_NONE;
   }

   /**
    * Get the text of this expression to build the text of an enclosing expression. The
    * quotes of a quoted identifier are restored.
    */
   public String toQuotedString() {
      return isQuotedField() ? getQuotedValue() : toString();
   }

   public void setValue(Object value) {
      this.value = (value != null) ? value : "";
   }

   /**
    * Set the value and type of this expression.
    */
   public void setValue(Object value, String type) {
      if(type.equals(EXPRESSION) || type.equals(VALUE) || type.equals(SUBQUERY)) {
         this.type = type;
      }
      else {
         this.type = FIELD;
      }

      this.value = (value != null) ? value : "";
   }

   /**
    * Get the value of expression.
    * @return expression value
    */
   public Object getValue() {
      return value;
   }

   /**
    * Get the type of this expression.
    */
   public String getType() {
      return type;
   }

   public int getSqlType() {
      if(!isSqlTypeSet()) {
         return Types.VARCHAR;
      }

      return sqlType;
   }

   public void setSqlType(int sqlType) {
      this.sqlType = sqlType;
   }

   /**
    * Whether the sql type is set.
    *
    */
   public boolean isSqlTypeSet() {
      return sqlType != -1;
   }

   /**
    * Check if a Float condition value compared with this expression is bound as the double
    * it widens to (0.1f -> 0.10000000149011612). Set for an expression built only on REAL
    * columns (e.g. real_col * 1), which a database such as DB2 types as a double that holds the
    * widened REAL values, so only the widened double equals them (Bug #83055). Read by
    * ConditionListHandler only when the sql type is not set and only for such a database.
    */
   public boolean isFloatAsReal() {
      return floatAsReal;
   }

   public void setFloatAsReal(boolean floatAsReal) {
      this.floatAsReal = floatAsReal;
   }

   /**
    * Check if a Float condition value compared with this expression may be bound as the
    * decimal it was typed as (0.15f -> 0.15). Read by ConditionListHandler only when the
    * sql type is not set, e.g. for a worksheet expression column.
    */
   public boolean isFloatAsDecimal() {
      return floatAsDecimal;
   }

   /**
    * Set whether a Float condition value compared with this expression may be bound as a
    * decimal. It is a hint for that conversion only and does not set the sql type, so the
    * condition value is not otherwise converted (bug #82410).
    */
   public void setFloatAsDecimal(boolean floatAsDecimal) {
      this.floatAsDecimal = floatAsDecimal;
   }

   /**
    * Check if this expression is a worksheet expression column whose condition values that are
    * Doubles are compared with it in double space (Bug #83008). Read by ConditionListHandler
    * only when the sql type is not set and only for a database (DB2) that types the parameter
    * markers from the expression and so compares a Double with the expression's decimal.
    */
   public boolean isCompareAsDouble() {
      return compareAsDouble;
   }

   public void setCompareAsDouble(boolean compareAsDouble) {
      this.compareAsDouble = compareAsDouble;
   }

   /**
    * Check if this expression is a column of a free SQL query (a SQL bound worksheet table) that
    * has no sql type and is typed double (Bug #85425). Such a column can be a high-scale decimal
    * on the database side (e.g. DECIMAL(12,4) / 3 is DECIMAL(31,23)), and the Double of a value
    * of 16 or more significant digits (0.3333333333333333) never equals it in decimal space. It
    * is compared in double space like {@link #isCompareAsDouble()}, but only for such a Double;
    * a shorter value keeps the plain comparison, which round-trips and can use an index.
    */
   public boolean isCompareLongDoubleAsDouble() {
      return compareLongDoubleAsDouble;
   }

   public void setCompareLongDoubleAsDouble(boolean compareLongDoubleAsDouble) {
      this.compareLongDoubleAsDouble = compareLongDoubleAsDouble;
   }

   /**
    * Check if this expression is the output of an aggregate of a table it mirrors (Bug #83922).
    * A Double condition value compared with it is the double the aggregate's decimal was stored
    * as, also when it is 2^53 or more, so it is compared in double space and bound as is
    * instead of as its exact decimal. Read by ConditionListHandler only with
    * {@link #isCompareAsDouble()} and only for a database that has the cast to double.
    */
   public boolean isAggregateOutput() {
      return aggregateOutput;
   }

   public void setAggregateOutput(boolean aggregateOutput) {
      this.aggregateOutput = aggregateOutput;
   }

   /**
    * Check if this expression is written as CAST(CAST(expression AS DECFLOAT(34)) AS DOUBLE)
    * in a condition (the DECFLOAT hop makes the DB2 conversion correctly rounded). It is
    * set by ConditionListHandler on a copy of the condition field (Bug #83008), and is applied
    * by SQLHelper after the field was quoted and its table was replaced by the alias.
    */
   public boolean isCastToDouble() {
      return castToDouble;
   }

   public void setCastToDouble(boolean castToDouble) {
      this.castToDouble = castToDouble;
   }

   public String toString() {
      String str = "";

      if(value != null) {
         if(type.equals(FIELD)) {
            str = (value != null ? value.toString() : "");
         }
         else if(type.equals(SUBQUERY)) {
            str = "(" + ((UniformSQL) value).toString() + ")";
         }
         else if(type.equals(EXPRESSION) || type.equals(VALUE)) {
            str = toString(value);
         }
         else {
            str = "";
         }

         return str;
      }

      return "";
   }

   /**
    * Get the string representation.
    */
   public String toString(Object value) {
      if(value instanceof Object[]) {
         Object[] arr = (Object[]) value;
         StringBuilder sb = new StringBuilder();

         for(int i = 0; i < arr.length; i++) {
            if(i > 0) {
               sb.append(',');
            }

            String text = toString(arr[i]);
            sb.append(text);
         }

         return sb.toString();
      }

      return value == null ? "" : value.toString();
   }

   /**
    * Parse the XML element that contains information on this express.
    */
   @Override
   public void parseXML(Element node) throws Exception {
      type = node.getAttribute("type");

      // @by vincentx, 2004-08-17
      // handles backward compatibility of xexpression types
      if(type.equalsIgnoreCase("OTHER")) {
          String val = getValue(node);

          if(XUtil.parseDate(val) != null) {
             type = VALUE;
             value = XUtil.parseDate(val);
          }
          else {
             type = EXPRESSION;
             value = val;
          }
      }
      else if(type.equals(SUBQUERY)) {
         NodeList nlist = Tool.getChildNodesByTagName(node, UniformSQL.XML_TAG);

         if(nlist != null) {
            UniformSQL subquery = new UniformSQL();

            subquery.parseXML((Element) nlist.item(0));
            value = subquery;
         }
      }
      else if(type.equals(FIELD)) {
         String nval = Tool.getValue(node);
         value = nval != null ? nval.trim() : nval;
         String quoteAttr = Tool.getAttribute(node, "quote");
         String column = Tool.getAttribute(node, "quotedColumn");
         quotedColumn = null;

         // a qualified quoted identifier, see writeXML
         if(quoteAttr == null && column != null && !column.isEmpty()) {
            quoteAttr = Tool.getAttribute(node, "columnQuote");
            quotedColumn = column;
         }

         // a missing or malformed value is unquoted
         if(String.valueOf(QUOTE_DOUBLE).equals(quoteAttr)) {
            quote = QUOTE_DOUBLE;
         }
         else if(String.valueOf(QUOTE_SINGLE).equals(quoteAttr)) {
            quote = QUOTE_SINGLE;
         }
         else {
            quotedColumn = null;
         }
      }
      else {
         String nval = getValue(node);

         if(nval != null) {
            if(nval.indexOf(",") > 0) {
               value = nval.split(",");
            }
            else {
               value = nval;
            }
         }
      }
   }

   /**
    * Get the text of a non-field expression element, decoded if writeXML encoded it.
    */
   private static String getValue(Element node) {
      String val = Tool.getValue(node);

      if("true".equals(Tool.getAttribute(node, UniformSQL.XML_ILLEGAL_CHARS_ATTR))) {
         val = Tool.decodeXMLIllegalChars(val);
      }

      return val;
   }

   /**
    * Generate the XML segment to represent this expression.
    */
   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<" + XML_TAG + " ");
      writer.print("type=\"" + type + "\"");

      if(isQuotedField()) {
         // a qualified quoted identifier (t."MixedCase") is not written with the quote
         // attribute, which older versions read as quoting the whole name ("t.MixedCase").
         // They ignore columnQuote and generate the name unquoted, as before
         if(quotedColumn != null) {
            writer.print(" columnQuote=\"" + quote + "\" quotedColumn=\"" +
               Tool.escape(quotedColumn) + "\"");
         }
         else {
            writer.print(" quote=\"" + quote + "\"");
         }
      }

      String exp = null;

      if(!type.equals(SUBQUERY) && value != null) {
         exp = "";

         if(value instanceof Object[]) {
            Object[] tmp = (Object[]) value;

            for(int i = 0; i < tmp.length; i++) {
               exp += (i > 0 ? "," : "") + tmp[i].toString();
            }
         }
         else if(type.equals(FIELD)) {
            exp = value.toString().trim();
         }
         else {
            exp = value.toString();
         }

         // a character XML 1.0 can't carry is encoded, and marked so the reader decodes
         // it. Other text is written as before. A field is a column name, not user text,
         // and is not encoded (Bug #77795)
         if(!type.equals(FIELD) && Tool.hasXMLIllegalChars(exp)) {
            exp = Tool.encodeXMLIllegalChars(exp);
            writer.print(" " + UniformSQL.XML_ILLEGAL_CHARS_ATTR + "=\"true\"");
         }
      }

      writer.println(">");

      if(type.equals(SUBQUERY)) {
         ((UniformSQL) value).writeXML(writer);
      }
      else {
         writer.print("<![CDATA[");

         if(exp != null) {
            writer.print(Tool.splitCDATAEnd(exp));
         }

         writer.println("]]>");
      }

      writer.println("</" + XML_TAG + ">");
   }

   @Override
   public Object clone() {
      try {
         XExpression expr = (XExpression) super.clone();
         Object value = expr.getValue();

         // @by jasons, attempt to clone value
         if(value instanceof Cloneable && !(value instanceof Object[])) {
            try {
               Method m = value.getClass().getMethod("clone", new Class[0]);

               if(m != null) {
                  expr.value = m.invoke(value, new Object[0]);
               }
               else {
                  expr.value = value;
               }
            }
            catch(Exception exc) {
               LOG.debug("Failed to clone value: " + value, exc);
               expr.value = value;
            }
         }
         else {
            expr.value = value;
         }

         return expr;
      }
      catch(Exception e) {
         LOG.error("Failed to clone object", e);
         return null;
      }
   }

   /**
    * Get the set function names list .
    */
   public static String[] getAllFunctionNames() {
      String[] funcs = new String[functionNameList.size()];
      functionNameList.copyInto(funcs);
      return funcs;
   }

   /**
    * Compare the values in the expression.
    */
   public boolean equals(Object obj) {
      try {
         XExpression exp = (XExpression) obj;
         return type.equals(exp.type) && value.equals(exp.value);
      }
      catch(Exception ex) {
         return false;
      }
   }

   private int quote = QUOTE_NONE;
   private String quotedColumn; // column segment of a qualified quoted identifier
   private Object value = "";
   private String type = FIELD;
   private int sqlType = -1;
   private boolean floatAsDecimal; // bind a Float value as a decimal, see isFloatAsDecimal()
   private boolean floatAsReal; // widen a Float value, see isFloatAsReal()
   private boolean castToDouble; // see isCastToDouble()
   private boolean compareAsDouble; // compare a Double value in double space, see isCompareAsDouble()
   private boolean compareLongDoubleAsDouble; // see isCompareLongDoubleAsDouble()
   private boolean aggregateOutput; // the output of a mirrored aggregate, see isAggregateOutput()

   private static Vector opList = new Vector();
   private static Vector functionNameList = new Vector();
   static {
      functionNameList.addElement("Sum");
      functionNameList.addElement("Avg");
      functionNameList.addElement("Count");
      functionNameList.addElement("Max");
      functionNameList.addElement("Min");
   }

   private static final Logger LOG =
      LoggerFactory.getLogger(XExpression.class);
}
