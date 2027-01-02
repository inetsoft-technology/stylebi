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
package inetsoft.report.filter;

import inetsoft.report.StyleConstants;
import inetsoft.report.lens.FormulaTableLens;
import inetsoft.uql.XConstants;
import inetsoft.uql.util.XUtil;
import inetsoft.util.*;
import inetsoft.util.script.*;
import inetsoft.util.script.graal.ScriptScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * This calc field formula to encapsulate many formula with script.
 *
 * @version 11.1, 2/28/2011
 * @author InetSoft Technology Corp
 */
public class CalcFieldFormula implements PercentageFormula, Formula2 {
   /**
    * Create a CalcFieldFormula instance.
    */
   public CalcFieldFormula(String expression, String[] aggs,
                           Formula[] sub, int[] secondColumns,
                           ScriptEnv senv, ScriptScope scope)
   {
      this.expression = expression;
      this.used = aggs;
      this.child = sub;

      if(expression == null || child == null || used == null ||
         secondColumns == null || child.length != used.length)
      {
         throw new RuntimeException("Invalid calc formula " + expression +
            ", aggs are: " + (aggs == null ? null : Arrays.asList(aggs)) +
            ", formula: " + (sub == null ? null : Arrays.asList(sub)) +
            ", columns length: " +
            (secondColumns == null ? null : secondColumns.length));
      }

      this.secondColumns = secondColumns;
      startPos = new int[child.length];
      isformula2 = new boolean[child.length];
      // this formula occupied the one column index
      int position = 1;

      for(int i = 0; i < startPos.length; i++) {
         startPos[i] = position;
         isformula2[i] = child[i] instanceof Formula2;
         position += (isformula2[i] ? 2 : 1);
      }

      if(position != secondColumns.length + 1) {
         throw new RuntimeException("Invalid calc formula, second columns is wrong");
      }

      // send from caller?
      this.senv = senv;
      this.scope = scope;
      initScipt();
   }

   // Needed to avoid Kyro error "Class cannot be created (missing no-arg constructor):"
   private CalcFieldFormula() { }

   /**
    * Reset the formula to start over.
    */
   @Override
   public void reset() {
      for(Formula formula : child) {
         formula.reset();
      }

      cnt = 0;
      clearResult();
   }

   /**
    * Add a value to the formula.
    */
   @Override
   public void addValue(Object v) {
      clearResult();

      if(v == null) {
         return;
      }

      // is array
      if(v instanceof Object[]) {
         Object[] vv = (Object[]) v;

         for(int i = 0; i < child.length; i++) {
            if(isformula2[i]) {
               child[i].addValue(new Object[] {vv[startPos[i]], vv[startPos[i] + 1]});
            }
            else {
               child[i].addValue(vv[startPos[i]]);
            }
         }
      }
      else {
         child[0].addValue(v);
      }

      cnt++;
   }

   /**
    * Add a double value to the formula.
    */
   @Override
   public void addValue(double v) {
      if(v == Tool.NULL_DOUBLE) {
         return;
      }

      child[0].addValue(v);
      cnt++;
      clearResult();
   }

   /**
    * Add double values to the formula.
    */
   @Override
   public void addValue(double[] v) {
      if(v[0] == Tool.NULL_DOUBLE) {
         return;
      }

      for(int i = 0; i < child.length; i++) {
         if(isformula2[i]) {
            child[i].addValue(new double[] {v[startPos[i]], v[startPos[i] + 1]});
         }
         else {
            child[i].addValue(v[startPos[i]]);
         }
      }

      cnt++;
      clearResult();
   }

   /**
    * Add a float value to the formula.
    */
   @Override
   public void addValue(float v) {
      if(v == Tool.NULL_FLOAT) {
         return;
      }

      child[0].addValue(v);
      cnt++;
      clearResult();
   }

   /**
    * Add a long value to the formula.
    */
   @Override
   public void addValue(long v) {
      if(v == Tool.NULL_LONG) {
         return;
      }

      child[0].addValue(v);
      cnt++;
      clearResult();
   }

   /**
    * Add an int value to the formula.
    */
   @Override
   public void addValue(int v) {
      if(v == Tool.NULL_INTEGER) {
         return;
      }

      child[0].addValue(v);
      cnt++;
      clearResult();
   }

   /**
    * Add a short value to the formula.
    */
   @Override
   public void addValue(short v) {
      if(v == Tool.NULL_SHORT) {
         return;
      }

      child[0].addValue(v);
      cnt++;
      clearResult();
   }

   /**
    * Set the default result option of this formula.
    * @param def <tt>true</tt> to use the default value of a formula if no
    * result, <tt>false</tt> to just return null.
    */
   @Override
   public void setDefaultResult(boolean def) {
      this.def = def;
   }

   /**
    * Get the default result option of this formula.
    * @return <tt>true</tt> to use the default value of a formula if no
    * result, <tt>false</tt> to just return null.
    */
   @Override
   public boolean isDefaultResult() {
      return def;
   }

   /**
    * Clear the result to avoid reading wrong cache result.
    */
   public void clearResult() {
      result = null;
   }

   /**
    * Get the formula result.
    */
   @Override
   public Object getResult() {
      if(cnt == 0) {
         return def ? 0D : null;
      }

      Object[] cachedResult = this.result;

      if(cachedResult == null) {
         cachedResult = result = new Object[] { getResult0() };
      }

      return cachedResult[0];
   }

   private Object getResult0() {
      Object result;
      ScriptScope scope = null;
      // a calculated field is written by end users, run it restricted (bug #77396)
      boolean restricted = FormulaContext.isRestricted();

      // execute the script object
      try {
         FormulaContext.setRestricted(true);
         result = senv.exec(script, scope = updateParameter(), null, null);
      }
      catch(Exception ex) {
         if(senv == null) {
            String msg = "Script failed, ScriptEnv is not available:\n" +
               XUtil.numbering(runtimeFormula);
            LOG.warn(msg, ex);
            throw new ScriptException(msg, ex);
         }

         String suggestion = senv.getSuggestion(ex, "field", scope);
         String msg = "Script error: " + ex.getMessage() +
            (suggestion != null ? "\nTo fix: " + suggestion : "") +
            "\nScript failed:\n" + XUtil.numbering(runtimeFormula);

         if(LOG.isDebugEnabled()) {
            LOG.debug(msg, ex);
         }
         else {
            LOG.warn(msg);
         }

         throw new ScriptException(msg, ex);
      }
      finally {
         FormulaContext.setRestricted(restricted);
      }

      if(result == null) {
         return null;
      }

      try {
         double douResult = getDouble(result);

         if(percentageType != 0 && total instanceof Number) {
            double totalNum = getDouble(total);

            if(totalNum == 0) {
               return def ? 0D : null;
            }

            return douResult / totalNum;
         }

         return convertDeclared(douResult);
      }
      catch(NumberFormatException ne) {
         return convertDeclared(result);
      }
   }

   /**
    * Convert a result to the declared data type of the calc field, as a row level calc field
    * does. A result that the type cannot hold is kept as is.
    */
   private Object convertDeclared(Object result) {
      if(declaredType == null || result == null || result instanceof Object[]) {
         return result;
      }

      Class<?> cls = Tool.getDataClass(declaredType);

      if(cls == null || cls.equals(result.getClass())) {
         return result;
      }

      Object converted = Tool.getData(declaredType, result);

      // a narrowing cast saturates or wraps and a text that is not a boolean becomes false,
      // so keep the result in those cases, as FormulaTableLens does for a row level calc field
      if(converted == null || FormulaTableLens.isOutOfRange(cls, result) ||
         FormulaTableLens.isUnconvertibleBoolean(cls, result))
      {
         return result;
      }

      return converted;
   }

   /**
    * Set the declared data type of the calc field (an XSchema type). The result of the formula
    * is converted to it. Null (the default) leaves the result as the script returns it.
    */
   public void setDeclaredType(String declaredType) {
      this.declaredType = declaredType;
      clearResult();
   }

   /**
    * Get the declared data type of the calc field.
    */
   public String getDeclaredType() {
      return declaredType;
   }

   /**
    * Get the formula double result.
    */
   @Override
   public double getDoubleResult() {
      return getDouble(getResult());
   }

   private double getDouble(Object value) {
      return (value instanceof Number) ? ((Number) value).doubleValue() :
         NumberParserWrapper.getDouble(value.toString());
   }

   /**
    * Check if the result is null.
    */
   @Override
   public boolean isNull() {
      return cnt == 0;
   }

   @Override
   public Object clone() {
      try {
         Object obj = super.clone();
         CalcFieldFormula cformula = (CalcFieldFormula) obj;
         cformula.child = new Formula[child.length];

         for(int i = 0; i < child.length; i++) {
            cformula.child[i] = (Formula) child[i].clone();
         }

         return obj;
      }
      catch(CloneNotSupportedException ex) {
         return this;
      }
   }

   /**
    * Open one script span over an aggregation that computes the results of {@code formulas}
    * (bug #76960, spec §14.3). A summary or crosstab runs one exec per group for each calc
    * field; with pooled worksheet contexts the span keeps one context for the whole
    * aggregation, so it pays one context clean instead of one per group. The span is lazy, so
    * an aggregation that runs no script takes no context. Without a calc field, or with an
    * env that has no pooled contexts (the pool off), this is {@link ScriptSpan#NONE}.
    */
   public static ScriptSpan openSpan(Formula[]... formulas) {
      for(Formula[] list : formulas) {
         if(list == null) {
            continue;
         }

         for(Formula formula : list) {
            if(formula instanceof CalcFieldFormula && ((CalcFieldFormula) formula).senv != null) {
               // all calc fields of one aggregation belong to one sandbox, so share one env
               return ((CalcFieldFormula) formula).senv.openSpan();
            }
         }
      }

      return ScriptSpan.NONE;
   }

   /**
    * Get percentage type.
    */
   @Override
   public int getPercentageType() {
      return percentageType;
   }

   /**
    * Set percentage type.
    * three types: StyleConstants.PERCENTAGE_NONE,
    *              StyleConstants.PERCENTAGE_OF_GROUP,
    *              StyleConstants.PERCENTAGE_OF_GRANDTOTAL.
    */
   @Override
   public void setPercentageType(int percentageType) {
      this.percentageType = (short) percentageType;
      clearResult();
   }

   /**
    * Set the total used to calculate percentage.
    * if percentage type is PERCENTAGE_NONE, it is ineffective to
    * invoke the method.
    */
   @Override
   public void setTotal(Object total) {
      this.total = total;
      clearResult();
   }

   /**
    * Get the original formula result without percentage.
    */
   @Override
   public Object getOriginalResult() {
      int perType = getPercentageType();
      // save/restore the cached result around the temporary type flip below --
      // getResult() caches its return value in `result`, and if this formula is
      // later read again via getResult() (e.g. this is the grand total cell,
      // which is also used as another cell's percentage denominator), it must
      // not see a stale value computed while percentageType was forced to NONE.
      Object[] savedResult = this.result;
      setPercentageType(StyleConstants.PERCENTAGE_NONE);
      clearResult();
      Object oresult = getResult();
      setPercentageType(perType);
      this.result = savedResult;

      return oresult;
   }

   /**
    * Get the total used as the denominator of a percentage. The result is not converted to the
    * declared type: the percentage numerator is the unconverted result, so a converted
    * (e.g. truncated to an integer) total would distort every percentage.
    */
   @Override
   public Object getPercentageTotal() {
      String type = declaredType;

      if(type == null) {
         return getOriginalResult();
      }

      declaredType = null;

      try {
         return getOriginalResult();
      }
      finally {
         declaredType = type;
      }
   }

   /**
    * Get formula display name.
    */
   @Override
   public String getDisplayName() {
      return Catalog.getCatalog().getString("Calc");
   }

   /**
    * Get formula name.
    */
   @Override
   public String getName() {
      return XConstants.CALC_FORMULA;
   }

   /**
    * (non-Javadoc)
    * @see inetsoft.report.filter.Formula2#getSecondaryColumns()
    */
   @Override
   public int[] getSecondaryColumns() {
      return secondColumns;
   }

   /**
    * Update the children formula value to parameter.
    */
   private ScriptScope updateParameter() {
      if(values == null) {
         values = new ConcurrentHashMap<>();
      }

      for(int i = 0; i < child.length; i++) {
         Object value = child[i].getResult();
         value = value == null ? NULL_VALUE_VAL : value;
         String key = used[i] == null ? NULL_VALUE_KEY : used[i];
         values.put(key, value);
      }

      if(valuesScriptable == null) {
         valuesScriptable = new ValuesScriptable();
         valuesScriptable.setParentScope(scope);
      }

      return valuesScriptable;
   }

   /**
    * Generate runtime scirpt. Every aggregate name in the expression is replaced by an
    * identifier derived from the name (upper case, illegal characters as '_'). Two different
    * names never share an identifier: a clash (e.g. "a b" and "a_b") gets a numbered suffix.
    */
   private void generateRuntimeScript() {
      List<String> names = Arrays.asList(used);
      String[] ids = new String[used.length];
      Set<String> taken = new HashSet<>();
      List<Integer> clashes = new ArrayList<>();

      for(int i = 0; i < used.length; i++) {
         if(used[i] == null) {
            continue;
         }

         String nname = legacyIdentifier(used[i]);

         if(taken.add(nname)) {
            ids[i] = nname;
         }
         else {
            clashes.add(i);
         }
      }

      for(int i : clashes) {
         String id = legacyIdentifier(used[i]) + "_" + i;

         while(!taken.add(id)) {
            id = id + "_";
         }

         ids[i] = id;
      }

      StringBuilder runtimes = new StringBuilder();
      int pos = 0;

      for(AggregateNameMatcher.Span span : AggregateNameMatcher.find(expression, names)) {
         runtimes.append(expression, pos, span.start);
         runtimes.append(ids[span.name]);
         pos = span.end;
      }

      runtimes.append(expression, pos, expression.length());
      runtimeFormula = runtimes.toString();

      for(int i = 0; i < used.length; i++) {
         if(ids[i] != null) {
            used[i] = ids[i];
         }
      }
   }

   private static String legacyIdentifier(String name) {
      StringBuilder buf = new StringBuilder();
      name.toUpperCase(java.util.Locale.ROOT).codePoints()
         .forEach(c -> buf.appendCodePoint(isScriptIdentifierPart(c) ? c : '_'));
      return buf.toString();
   }

   /**
    * Check if a code point may appear in a script (ECMAScript) identifier.
    */
   private static boolean isScriptIdentifierPart(int c) {
      // the zero width (non-)joiners are legal. U+2E2F is a letter to java but not to ECMAScript
      return c == '$' || c == 0x200C || c == 0x200D ||
         Character.isUnicodeIdentifierPart(c) && !Character.isIdentifierIgnorable(c) && c != 0x2E2F;
   }

   /**
    * Init script object.
    */
   private void initScipt() {
      generateRuntimeScript();

      Consumer<Exception> handler = (Exception ex) -> {
         String suggestion = senv.getSuggestion(ex, "field", scope);
         String msg = "Script error: " + ex.getMessage() +
            (suggestion != null ? "\nTo fix: " + suggestion : "") +
            "\nScript failed:\n" + XUtil.numbering(runtimeFormula);


         if(LOG.isDebugEnabled()) {
            LOG.debug(msg, ex);
         }
         else {
            LOG.warn(msg);
         }
      };

      script = scriptCache.get(runtimeFormula, senv, handler);
   }

   /**
    * Get the expression.
    */
   public String getExpression() {
      return expression;
   }

   public String toString() {
      return "CalcFieldFormula[" + expression +
             ", aggs: " + (used == null ? null : Arrays.asList(used)) +
             ", formula: " + (child == null ? null : Arrays.asList(child)) +
             ", columns length: " +
             (secondColumns == null ? null : secondColumns.length) +
             ", percentage: " + percentageType + "]";
   }

   private void readObject(ObjectInputStream in) throws ClassNotFoundException, IOException {
      in.defaultReadObject();
   }

   /**
    * Write object.
    */
   private void writeObject(ObjectOutputStream out) throws IOException {
      // make sure result is calculated and stored before script env is lost since we can't
      // serialize scriptable, which may have reference far and beyond.
      try {
         getResult();
      }
      catch(Exception ex) {
         // already logged in getResult0 so no need to repeat it here (45486).
      }

      out.defaultWriteObject();
   }

   private class ValuesScriptable implements DynamicScope {
      @Override
      public Object getMember(String name) {
         String key = name == null ? NULL_VALUE_KEY : name;

         if(values != null && values.containsKey(key)) {
            Object value = values.get(key);
            return value == NULL_VALUE_VAL ? null : value;
         }

         return null;
      }

      @Override
      public boolean hasMember(String name) {
         String key = name == null ? NULL_VALUE_KEY : name;
         return values != null && values.containsKey(key);
      }

      @Override
      public void putMember(String name, Object value) {
         // values are populated by updateParameter(); no-op for script writes
      }

      @Override
      public Object[] getMemberKeys() {
         return values == null ? new Object[0] : values.keySet().toArray();
      }

      @Override
      public ScriptScope getParentScope() {
         return parent;
      }

      public void setParentScope(ScriptScope parent) {
         this.parent = parent;
      }

      private ScriptScope parent;
   }

   private String expression;
   private String declaredType;
   private String[] used;
   private Formula[] child;
   private int[] secondColumns;

   private short percentageType = (short) StyleConstants.PERCENTAGE_NONE;
   private Object total = null;
   private int cnt = 0;
   private boolean def;
   private transient Map<String, Object> values;
   private static final String NULL_VALUE_KEY = "__INETSOFT_NULL_VALUE_KEY__";
   private static final Object NULL_VALUE_VAL = new Object();

   private static final Logger LOG = LoggerFactory.getLogger(CalcFieldFormula.class);
   // some child maybe Formula2, use this to locate formula column efficient
   private transient int[] startPos;
   private transient boolean[] isformula2;

   // script runtime
   private Object[] result; // result holder
   private transient ScriptScope scope;
   private transient ValuesScriptable valuesScriptable;
   private transient ScriptEnv senv;
   private transient Object script;
   private transient String runtimeFormula;

   private static final ScriptCache scriptCache = new ScriptCache(100, 60000);
}
