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
package inetsoft.util.script.graal;

import org.graalvm.polyglot.Context;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class ScriptFunctionTest {
   private Context ctx;

   @BeforeEach void setup() { ctx = Context.create("js"); }
   @AfterEach void teardown() { ctx.close(); }

   /** Records the arguments a script function was invoked with. */
   public static final class Target {
      public String name;
      public boolean visible = true; // non-default so we can detect "false was passed"
      public int count = -1;
      public double ratio = -1.0;
      public char ch = 'X';
      public String label;
      public boolean called;

      public void setActionVisible(String name, boolean visible) {
         this.called = true;
         this.name = name;
         this.visible = visible;
      }

      public void setCount(int count) {
         this.called = true;
         this.count = count;
      }

      public long big = -1L;
      public short small = -1;
      public Object any;

      public void setAny(Object any) {
         this.called = true;
         this.any = any;
      }

      public void setBig(long big) {
         this.called = true;
         this.big = big;
      }

      public void setSmall(short small) {
         this.called = true;
         this.small = small;
      }

      public void setRatio(double ratio) {
         this.called = true;
         this.ratio = ratio;
      }

      public void setChar(char ch) {
         this.called = true;
         this.ch = ch;
      }

      public void setLabel(String label) {
         this.called = true;
         this.label = label;
      }

      public String parse() {
         throw new NumberFormatException("Cannot parse null string");
      }

      public String failQuietly() {
         throw new IllegalStateException();
      }

      public String ok() {
         return "fine";
      }
   }

   /**
    * Bug #82781: a host Long that a double cannot hold (a row value above 2^53) passed to a
    * script function must arrive as that exact Long, not fail as a lossy coercion to double.
    */
   @Test
   void hostLongAbove2Pow53ArgArrivesExact() {
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setAny", new ScriptFunction(t, Target.class, "setAny", Object.class));
      ctx.getBindings("js").putMember(
         "setBig", new ScriptFunction(t, Target.class, "setBig", long.class));
      ctx.getBindings("js").putMember("lng", Long.valueOf(9007199254740993L));

      ctx.eval("js", "setAny(lng)");
      assertEquals(Long.valueOf(9007199254740993L), t.any);

      ctx.eval("js", "setAny([lng, 'x'])");
      assertArrayEquals(new Object[] { 9007199254740993L, "x" }, (Object[]) t.any);

      ctx.eval("js", "setBig(lng)");
      assertEquals(9007199254740993L, t.big);

      ctx.getBindings("js").putMember("lng", Long.valueOf(Long.MIN_VALUE + 1));
      ctx.eval("js", "setAny(lng)");
      assertEquals(Long.valueOf(Long.MIN_VALUE + 1), t.any);
   }

   @Test
   void omittedBooleanArgDefaultsToFalse() {
      // Bug #75525: setActionVisible('Edit') omits the trailing boolean; the
      // reflective invocation must default it to false (Rhino behavior), not
      // fail trying to unbox null into a primitive boolean.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setActionVisible",
         new ScriptFunction(t, Target.class, "setActionVisible", String.class, boolean.class));

      ctx.eval("js", "setActionVisible('Edit')");

      assertTrue(t.called);
      assertEquals("Edit", t.name);
      assertFalse(t.visible, "omitted boolean argument should default to false");
   }

   @Test
   void explicitBooleanArgPreserved() {
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setActionVisible",
         new ScriptFunction(t, Target.class, "setActionVisible", String.class, boolean.class));

      ctx.eval("js", "setActionVisible('Edit', true)");

      assertTrue(t.visible, "explicit boolean argument should be preserved");
   }

   @Test
   void omittedNumericArgDefaultsToZero() {
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setCount", new ScriptFunction(t, Target.class, "setCount", int.class));

      ctx.eval("js", "setCount()");

      assertTrue(t.called);
      assertEquals(0, t.count, "omitted numeric argument should default to 0");
   }

   @Test
   void numericArgIsNarrowed() {
      // a script number (Double) passed to an int parameter must still be narrowed
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setCount", new ScriptFunction(t, Target.class, "setCount", int.class));

      ctx.eval("js", "setCount(42)");

      assertEquals(42, t.count);
   }

   @Test
   void numericStringArgIsCoerced() {
      // Bug #75611: a numeric string (e.g. CALC.edate(date, '3')) passed to an
      // int parameter must be coerced to a number, matching Rhino's argument
      // conversion, rather than failing the reflective invocation.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setCount", new ScriptFunction(t, Target.class, "setCount", int.class));

      ctx.eval("js", "setCount('3')");

      assertTrue(t.called);
      assertEquals(3, t.count, "numeric string argument should be coerced to int");
   }

   @Test
   void unparseableNumericStringArgBecomesZero() {
      // Bug #75611: an unparseable string to a numeric parameter degrades to
      // NaN -> 0 (Rhino ScriptRuntime.toNumber parity), not an invocation error.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setCount", new ScriptFunction(t, Target.class, "setCount", int.class));

      ctx.eval("js", "setCount('abc')");

      assertTrue(t.called);
      assertEquals(0, t.count, "unparseable numeric string should coerce to 0");
   }

   @Test
   void numericStringArgIsCoercedToDouble() {
      // Bug #75611: numeric string coercion also applies to double parameters.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setRatio", new ScriptFunction(t, Target.class, "setRatio", double.class));

      ctx.eval("js", "setRatio('2.5')");

      assertTrue(t.called);
      assertEquals(2.5, t.ratio, 0.0, "numeric string argument should be coerced to double");
   }

   @Test
   void booleanArgIsCoercedToNumber() {
      // Bug #75611 side effect: a JS boolean passed to a numeric parameter
      // coerces to 1/0 (JS ToNumber / Rhino parity), rather than failing the
      // reflective invocation. Lock in this widened behavior.
      Target t1 = new Target();
      ctx.getBindings("js").putMember(
         "setCount", new ScriptFunction(t1, Target.class, "setCount", int.class));
      ctx.eval("js", "setCount(true)");
      assertTrue(t1.called);
      assertEquals(1, t1.count, "boolean true should coerce to 1");

      Target t2 = new Target();
      ctx.getBindings("js").putMember(
         "setCount", new ScriptFunction(t2, Target.class, "setCount", int.class));
      ctx.eval("js", "setCount(false)");
      assertEquals(0, t2.count, "boolean false should coerce to 0");
   }

   @Test
   void omittedDoubleArgDefaultsToZero() {
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setRatio", new ScriptFunction(t, Target.class, "setRatio", double.class));

      ctx.eval("js", "setRatio()");

      assertTrue(t.called);
      assertEquals(0.0, t.ratio, 0.0, "omitted double argument should default to 0.0");
   }

   @Test
   void booleanArgIsCoercedToString() {
      // Bug #75693: a JS boolean passed to a String parameter must be coerced to
      // "true"/"false" (Rhino ScriptRuntime.toString parity), e.g.
      // bindingInfo.setGroupTotal("reseller", ROW_HEADER, true) on the
      // setGroupTotal(String, int, String) overload, rather than failing the
      // reflective invocation ("Failed to invoke script function").
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setLabel", new ScriptFunction(t, Target.class, "setLabel", String.class));

      ctx.eval("js", "setLabel(true)");

      assertTrue(t.called);
      assertEquals("true", t.label, "boolean true should coerce to \"true\"");
   }

   @Test
   void numberArgIsCoercedToString() {
      // A whole JS number bound to a String parameter stringifies as an integer
      // ("3", not "3.0"), matching JS ToString.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setLabel", new ScriptFunction(t, Target.class, "setLabel", String.class));

      ctx.eval("js", "setLabel(3)");

      assertTrue(t.called);
      assertEquals("3", t.label, "whole number should coerce to \"3\"");
   }

   @Test
   void arrayArgIsJoinedForStringParam() {
      // Bug #81781: a JS array bound to a String parameter must be joined with
      // commas like JS ToString ("1,2"), not the Java identity text
      // "[Ljava.lang.Object;@<hash>".
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setLabel", new ScriptFunction(t, Target.class, "setLabel", String.class));

      ctx.eval("js", "setLabel([1, 2])");
      assertEquals("1,2", t.label);

      ctx.eval("js", "setLabel(['a', 'b'])");
      assertEquals("a,b", t.label);

      ctx.eval("js", "setLabel([1, [2, 3], null, 'x'])");
      assertEquals("1,2,3,,x", t.label);

      ctx.eval("js", "setLabel([])");
      assertEquals("", t.label);
   }

   @Test
   void fractionalNumberArgIsCoercedToString() {
      // A fractional JS number bound to a String parameter keeps its decimal
      // form ("3.5"), exercising the String.valueOf branch of toStringValue.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setLabel", new ScriptFunction(t, Target.class, "setLabel", String.class));

      ctx.eval("js", "setLabel(3.5)");

      assertTrue(t.called);
      assertEquals("3.5", t.label, "fractional number should coerce to \"3.5\"");
   }

   @Test
   void stringArgToStringParamPreserved() {
      // A String argument bound to a String parameter is passed through unchanged.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setLabel", new ScriptFunction(t, Target.class, "setLabel", String.class));

      ctx.eval("js", "setLabel('show')");

      assertEquals("show", t.label, "string argument should be preserved");
   }

   @Test
   void omittedCharArgDefaultsToNul() {
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setChar", new ScriptFunction(t, Target.class, "setChar", char.class));

      ctx.eval("js", "setChar()");

      assertTrue(t.called);
      assertEquals('\0', t.ch, "omitted char argument should default to '\\0'");
   }

   // Bug #76862: an opt-in strict-arity function must reject a wrong-argument-count call
   // instead of silently padding, so a caller aiming at a 3-arg field-keyed method (e.g.
   // bindingInfo.setTopNReverse(field, reverse, type)) who only supplies 1 argument gets a
   // clear error rather than the argument binding to the wrong parameter.
   @Test
   void strictArityRejectsTooFewArguments() {
      Target t = new Target();
      ScriptFunction fn = new ScriptFunction(
         t, Target.class, "setActionVisible", true, String.class, boolean.class);
      ctx.getBindings("js").putMember("setActionVisible", fn);

      Exception ex = assertThrows(RuntimeException.class,
         () -> ctx.eval("js", "setActionVisible('Edit')"));
      assertFalse(t.called, "strict-arity function must not invoke the method at all");
      assertTrue(ex.getMessage().contains("setActionVisible"));
   }

   @Test
   void strictArityAllowsExactArgumentCount() {
      Target t = new Target();
      ScriptFunction fn = new ScriptFunction(
         t, Target.class, "setActionVisible", true, String.class, boolean.class);
      ctx.getBindings("js").putMember("setActionVisible", fn);

      ctx.eval("js", "setActionVisible('Edit', true)");

      assertTrue(t.called);
      assertEquals("Edit", t.name);
      assertTrue(t.visible);
   }

   @Test
   void nonStrictFunctionStillPadsMissingArguments() {
      // Default (non-strict) registrations must be unaffected by the new opt-in flag.
      Target t = new Target();
      ScriptFunction fn = new ScriptFunction(
         t, Target.class, "setActionVisible", false, String.class, boolean.class);
      ctx.getBindings("js").putMember("setActionVisible", fn);

      ctx.eval("js", "setActionVisible('Edit')");

      assertTrue(t.called);
      assertFalse(t.visible, "non-strict function should still pad the omitted argument");
   }

   public static final class Thrower {
      public void fail(String name) {
         throw new IllegalArgumentException("boom: " + name);
      }

      public void failNoMessage(String name) {
         throw new IllegalStateException();
      }
   }

   @Test
   void targetExceptionMessageReachesScriptError() {
      // Bug #78585: the guard text thrown by the bound method must not be lost behind the
      // generic wrapper message.
      ctx.getBindings("js").putMember(
         "fail", new ScriptFunction(new Thrower(), Thrower.class, "fail", String.class));

      Exception ex = assertThrows(Exception.class, () -> ctx.eval("js", "fail(\"x\")"));
      assertTrue(ex.getMessage().contains("Failed to invoke script function: fail"));
      assertTrue(ex.getMessage().contains("boom: x"), ex.getMessage());
   }

   @Test
   void targetExceptionWithoutMessageKeepsGenericText() {
      ScriptFunction fn = new ScriptFunction(
         new Thrower(), Thrower.class, "failNoMessage", String.class);

      RuntimeException ex = assertThrows(RuntimeException.class, () -> fn.execute());
      assertEquals("Failed to invoke script function: failNoMessage", ex.getMessage());
      assertInstanceOf(IllegalStateException.class, ex.getCause());
   }

   @Test
   void errorMessageIncludesCauseMessage() {
      // Bug #81551: the InvocationTargetException wrapper hid the real error.
      ScriptFunction fn = new ScriptFunction(new Target(), Target.class, "parse");

      RuntimeException ex = assertThrows(RuntimeException.class, fn::execute);

      assertEquals("Failed to invoke script function: parse: Cannot parse null string",
                   ex.getMessage());
      assertInstanceOf(NumberFormatException.class, ex.getCause());
   }

   @Test
   void errorWithoutCauseMessageKeepsNameOnly() {
      ScriptFunction fn = new ScriptFunction(new Target(), Target.class, "failQuietly");

      RuntimeException ex = assertThrows(RuntimeException.class, fn::execute);

      assertEquals("Failed to invoke script function: failQuietly", ex.getMessage());
      assertInstanceOf(IllegalStateException.class, ex.getCause());
   }

   @Test
   void strictArityMessageIsUnchanged() {
      ScriptFunction fn = new ScriptFunction(
         new Thrower(), Thrower.class, "fail", true, String.class);

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> fn.execute());
      assertEquals("fail() expects 1 argument, got 0", ex.getMessage());
   }

   @Test
   void successfulCallStillReturnsValue() {
      ScriptFunction fn = new ScriptFunction(new Target(), Target.class, "ok");

      assertEquals("fine", fn.execute());
   }

   /** Boolean-parameter targets for Bug #81683. */
   public static final class BoolTarget {
      public Boolean prim;
      public Boolean wrapper = Boolean.TRUE; // non-default
      public boolean called;

      public void setPrim(boolean b) {
         called = true;
         prim = b;
      }

      public void setWrapper(Boolean b) {
         called = true;
         wrapper = b;
      }
   }

   private BoolTarget callBool(String method, Class<?> ptype, String arg) throws Exception {
      BoolTarget t = new BoolTarget();
      ctx.getBindings("js").putMember(
         "f", new ScriptFunction(t, BoolTarget.class, method, ptype));
      ctx.eval("js", "f(" + arg + ")");
      return t;
   }

   @Test
   void booleanParamUsesJsTruthiness() throws Exception {
      // Bug #81683: Table1.setActionVisible('Edit', 1) failed with "argument type
      // mismatch"; Rhino coerced via ScriptRuntime.toBoolean. Note 'false' is true.
      String[] truthy = {"1", "2.5", "-1", "'true'", "'false'", "'abc'", "{}", "[]",
                         "new Date()", "true"};
      String[] falsy = {"0", "''", "false", "NaN", "null", "undefined"};

      for(String arg : truthy) {
         assertTrue(callBool("setPrim", boolean.class, arg).prim, "primitive " + arg);
         assertTrue(callBool("setWrapper", Boolean.class, arg).wrapper, "wrapper " + arg);
      }

      for(String arg : falsy) {
         assertFalse(callBool("setPrim", boolean.class, arg).prim, "primitive " + arg);
      }

      for(String arg : new String[] {"0", "''", "false"}) {
         assertFalse(callBool("setWrapper", Boolean.class, arg).wrapper, "wrapper " + arg);
      }
   }

   @Test
   void booleanWrapperNullStaysNull() throws Exception {
      // unchanged: a Boolean wrapper receiving null/undefined keeps null
      // ("unset"); only the primitive defaults to false (#75525)
      assertNull(callBool("setWrapper", Boolean.class, "null").wrapper);
      assertNull(callBool("setWrapper", Boolean.class, "undefined").wrapper);
   }

   @Test
   void numericBooleanArgOnActionVisibleShape() {
      // the reported call shape: (String, boolean) with a number
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setActionVisible",
         new ScriptFunction(t, Target.class, "setActionVisible", String.class, boolean.class));

      ctx.eval("js", "setActionVisible('Edit', 1)");
      assertTrue(t.visible);
      ctx.eval("js", "setActionVisible('Edit', 0)");
      assertFalse(t.visible);
   }

   @Test
   void nanAndInfinityReachNumberParameter() {
      // Bug #81780: NaN/Infinity must reach a number parameter unchanged (as Rhino's
      // FunctionObject did), not be turned into null and then the default 0.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setRatio", new ScriptFunction(t, Target.class, "setRatio", double.class));

      ctx.eval("js", "setRatio(NaN)");
      assertTrue(Double.isNaN(t.ratio));

      ctx.eval("js", "setRatio(Infinity)");
      assertEquals(Double.POSITIVE_INFINITY, t.ratio);

      ctx.eval("js", "setRatio(-Infinity)");
      assertEquals(Double.NEGATIVE_INFINITY, t.ratio);

      ctx.eval("js", "setRatio(1/0)");
      assertEquals(Double.POSITIVE_INFINITY, t.ratio);
   }

   @Test
   void nanAndInfinityBecomeZeroForIntParameter() {
      // Bug #81780: JavaScript ToInt32 maps NaN/+-Infinity to 0; Number.intValue()
      // would saturate the infinities to Integer.MAX/MIN_VALUE.
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setCount", new ScriptFunction(t, Target.class, "setCount", int.class));

      for(String arg : new String[] { "NaN", "Infinity", "-Infinity", "1/0", "-1/0" }) {
         t.count = -1;
         ctx.eval("js", "setCount(" + arg + ")");
         assertEquals(0, t.count, arg);
      }

      ctx.eval("js", "setCount(7)");
      assertEquals(7, t.count);
   }

   @Test
   void nanAndInfinityBecomeZeroForLongShortAndCharParameters() {
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setBig", new ScriptFunction(t, Target.class, "setBig", long.class));
      ctx.getBindings("js").putMember(
         "setSmall", new ScriptFunction(t, Target.class, "setSmall", short.class));
      ctx.getBindings("js").putMember(
         "setChar", new ScriptFunction(t, Target.class, "setChar", char.class));

      for(String arg : new String[] { "NaN", "Infinity", "-Infinity" }) {
         t.big = -1L;
         t.small = -1;
         t.ch = 'X';
         ctx.eval("js", "setBig(" + arg + ")");
         ctx.eval("js", "setSmall(" + arg + ")");
         ctx.eval("js", "setChar(" + arg + ")");
         assertEquals(0L, t.big, arg);
         assertEquals(0, t.small, arg);
         assertEquals('\0', t.ch, arg);
      }

      ctx.eval("js", "setBig(5000000000)");
      assertEquals(5000000000L, t.big);
   }

   @Test
   void nanAndInfinityReachTextParameterAsJavaScriptText() {
      Target t = new Target();
      ctx.getBindings("js").putMember(
         "setLabel", new ScriptFunction(t, Target.class, "setLabel", String.class));

      ctx.eval("js", "setLabel(NaN)");
      assertEquals("NaN", t.label);

      ctx.eval("js", "setLabel(Infinity)");
      assertEquals("Infinity", t.label);

      ctx.eval("js", "setLabel(-Infinity)");
      assertEquals("-Infinity", t.label);
   }
}
