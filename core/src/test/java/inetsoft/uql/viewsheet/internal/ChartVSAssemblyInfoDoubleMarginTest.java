package inetsoft.uql.viewsheet.internal;

import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83008. The condition of a brushed / show details / lasso point on a number with a
 * fraction: a fixed +-0.0001 margin selected the neighbouring values 2.4999 and 2.5001 of 2.5; a
 * margin of a few ulps of a double did not reach a REAL (float) cell, whose declared type is
 * double but whose text is the float's shortest text, and it was turned into a different number
 * by the DB2 bind (which binds a number that is not a Double as text; a Double is bound as a double).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartVSAssemblyInfoDoubleMarginTest {
   // ---- double / decimal cells (a dimension): the text is the value, no margin

   @Test
   void neighboursOfDoublePointAreNotSelected() {
      Condition cond = pointCondition("2.5", false, false);

      assertEquals(XCondition.BETWEEN, cond.getOperation());
      assertTrue(cond.evaluate(2.5));
      assertFalse(cond.evaluate(2.4999));
      assertFalse(cond.evaluate(2.5001));
      assertFalse(cond.evaluate(2.50005));
   }

   @Test
   void doubleDimensionIsSelectedByItsOwnText() {
      // the text of a double is its shortest text and parses back to the same double
      double noise = 0.1 + 0.2;
      Condition cond = pointCondition(Double.toString(noise), false, false);
      assertTrue(cond.evaluate(noise));
      assertFalse(cond.evaluate(0.3));
      assertFalse(cond.evaluate(Math.nextUp(noise)));
      assertTrue(pointCondition("0.3", false, false).evaluate(0.3));
   }

   @Test
   void boundsAreTheValueAndDoNotReachNeighbours() {
      // DECIMAL(20,10) values a few 1e-8 / 1e-10 apart, and the values with a run of 0s / 9s
      // that the DB2 text tidy used to damage
      for(String v : new String[] { "2.5", "-2.5", "0.1", "123456.7891", "1000000.5",
                                    "-1000000.5001", "12345678.1234", "1.0000001", "1.9999999",
                                    "1.5000000123", "7.1000000001", "10.0000001" })
      {
         Condition cond = pointCondition(v, false, false);
         double d = Double.parseDouble(v);
         assertEquals(d, ((Number) cond.getValue(0)).doubleValue(), v);
         assertEquals(d, ((Number) cond.getValue(1)).doubleValue(), v);
         assertTrue(cond.evaluate(d), v);
         assertTrue(cond.evaluate(new BigDecimal(v)), v);

         for(String step : new String[] { "0.0001", "0.00000001", "0.0000000001" }) {
            // a double cannot tell a step below its own resolution
            if(Double.parseDouble(step) <= 4 * Math.ulp(d)) {
               continue;
            }

            assertFalse(cond.evaluate(new BigDecimal(v).subtract(new BigDecimal(step))), v + step);
            assertFalse(cond.evaluate(new BigDecimal(v).add(new BigDecimal(step))), v + step);
            assertFalse(cond.evaluate(new BigDecimal(v).add(new BigDecimal(step)).doubleValue()),
                        v + step);
         }
      }
   }

   // ---- float (REAL) cells: declared double, Float cells, the float's shortest text

   @Test
   void floatCellIsSelectedAndNotItsNeighbours() {
      for(float f : new float[] { 0.1f, 2.3f, 19.99f, 2.5f, 1.0000001f, 176366.72f, -0.1f,
                                  -19.99f, 0.3f })
      {
         Condition cond = pointCondition(Float.toString(f), true, false);
         assertTrue(cond.evaluate(f), "" + f);
         assertFalse(cond.evaluate(Math.nextUp(f)), "up " + f);
         assertFalse(cond.evaluate(Math.nextDown(f)), "down " + f);
         // the same text is a different value as a double, which a float cell is not
         assertFalse(cond.evaluate(Math.nextUp(Math.nextUp(f))), "up2 " + f);
         assertFalse(cond.evaluate(Math.nextDown(Math.nextDown(f))), "down2 " + f);
      }
   }

   @Test
   void floatCellBoundIsExactlyTheFloat() {
      Condition cond = pointCondition("0.1", true, false);
      assertEquals((double) 0.1f, ((Number) cond.getValue(0)).doubleValue());
      assertEquals((double) 0.1f, ((Number) cond.getValue(1)).doubleValue());
      // the same text of a double cell is the double
      cond = pointCondition("0.1", false, false);
      assertEquals(0.1, ((Number) cond.getValue(0)).doubleValue());
   }

   @Test
   void floatCellDoesNotReachDecimalNeighbours() {
      // a REAL column and a DECIMAL(20,10) column in the same worksheet: the decimal neighbours
      // 1e-8 / 1e-10 apart are closer than one float ulp (1.2e-7 at 1.0)
      Condition cond = pointCondition("1.5", true, false);
      assertTrue(cond.evaluate(1.5f));
      assertFalse(cond.evaluate(1.50000001));
      assertFalse(cond.evaluate(1.4999999999));
      assertFalse(cond.evaluate(new BigDecimal("1.5000000001")));
   }

   @Test
   void floatLassoSelectsTheFloatCells() {
      float[] all = { 0.1f, 2.3f, 2.5f, 19.99f };
      ConditionList conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE, false, true,
                                       "2.3", "19.99");
      assertTrue(evaluate(conds, 2.3f));
      assertTrue(evaluate(conds, 2.5f));
      assertTrue(evaluate(conds, 19.99f));
      assertFalse(evaluate(conds, 0.1f));
      assertFalse(evaluate(conds, Math.nextDown(2.3f)));
      assertFalse(evaluate(conds, Math.nextUp(19.99f)));

      conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE, false, true, "0.1");

      for(float f : all) {
         assertEquals(f == 0.1f, evaluate(conds, f), "" + f);
      }

      assertFalse(evaluate(conds, Math.nextUp(0.1f)));
      assertFalse(evaluate(conds, Math.nextDown(0.1f)));
   }

   @Test
   void floatFlagIsKeptByObjectConstructorAndXml() throws Exception {
      assertTrue(new VSFieldValue("A", Float.valueOf(0.1f), true).isFloatData());
      assertFalse(new VSFieldValue("A", Double.valueOf(0.1), true).isFloatData());
      assertFalse(new VSFieldValue("A", "0.1").isFloatData());

      VSFieldValue value = new VSFieldValue("A", Float.valueOf(0.1f), true);
      assertTrue(((VSFieldValue) value.clone()).isFloatData());

      java.io.StringWriter buf = new java.io.StringWriter();
      value.writeXML(new java.io.PrintWriter(buf));
      VSFieldValue parsed = new VSFieldValue();
      parsed.parseXML(inetsoft.util.CoreTool.parseXML(new java.io.StringReader(buf.toString()))
                         .getDocumentElement());
      assertTrue(parsed.isFloatData());
      assertEquals("0.1", parsed.getFieldValue().getValue());

      buf = new java.io.StringWriter();
      new VSFieldValue("A", "0.1").writeXML(new java.io.PrintWriter(buf));
      parsed = new VSFieldValue();
      parsed.parseXML(inetsoft.util.CoreTool.parseXML(new java.io.StringReader(buf.toString()))
                         .getDocumentElement());
      assertFalse(parsed.isFloatData());
   }

   // ---- a computed value (a measure) keeps the margin

   @Test
   void measureKeepsTheRoundOffMargin() {
      assertTrue(pointCondition("0.3", false, true).evaluate(0.1 + 0.2));
      assertTrue(pointCondition("0.30000000000000004", false, true).evaluate(0.3));
      assertFalse(pointCondition("2.5", false, true).evaluate(2.4999));
      assertFalse(pointCondition("2.5", false, true).evaluate(2.5001));
   }

   @Test
   void floatMeasureIsSelectedExactlyLikeAFloatDimension() {
      // the none formula / max / min of a REAL column is a Float measure cell
      for(float f : new float[] { 0.1f, 2.3f, 19.99f, 2.5f, 1.0000001f, -0.1f }) {
         Condition cond = pointCondition(Float.toString(f), true, true);
         assertEquals((double) f, ((Number) cond.getValue(0)).doubleValue(), "" + f);
         assertEquals((double) f, ((Number) cond.getValue(1)).doubleValue(), "" + f);
         assertTrue(cond.evaluate(f), "" + f);
         assertFalse(cond.evaluate(Math.nextUp(f)), "up " + f);
         assertFalse(cond.evaluate(Math.nextDown(f)), "down " + f);
      }
   }

   @Test
   void floatMeasureLassoHasNoMargin() {
      ConditionList conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE, true, true,
                                       "2.3", "19.99");
      assertTrue(evaluate(conds, 2.3f));
      assertTrue(evaluate(conds, 2.5f));
      assertTrue(evaluate(conds, 19.99f));
      assertFalse(evaluate(conds, Math.nextDown(2.3f)));
      assertFalse(evaluate(conds, Math.nextUp(19.99f)));
      Condition lo = conds.getConditionItem(0).getCondition();
      assertEquals((double) 2.3f, ((Number) lo.getValue(0)).doubleValue());

      conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE, true, true, "0.1");
      assertTrue(evaluate(conds, 0.1f));
      assertFalse(evaluate(conds, Math.nextUp(0.1f)));
      assertFalse(evaluate(conds, Math.nextDown(0.1f)));
   }

   @Test
   void marginIsFewUlps() {
      assertEquals(0, ChartVSAssemblyInfo.doubleMargin(0) > 0 ? 0 : 1);
      assertTrue(ChartVSAssemblyInfo.doubleMargin(1E6) < 1E-8);
      assertTrue(ChartVSAssemblyInfo.doubleMargin(2.5) > Math.ulp(2.5));
      assertEquals(ChartVSAssemblyInfo.doubleMargin(-2.5), ChartVSAssemblyInfo.doubleMargin(2.5));
   }

   @Test
   void logicalRangeOfDimensionIsExactAndOfMeasureHasMarginOnce() {
      ConditionList conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE, false, false,
                                       "3.5", "1.5", "5.5", "2.5", "4.5");
      Condition lo = ((ConditionItem) conds.getConditionItem(0)).getCondition();
      Condition hi = ((ConditionItem) conds.getConditionItem(2)).getCondition();
      assertEquals(1.5, ((Number) lo.getValue(0)).doubleValue());
      assertEquals(5.5, ((Number) hi.getValue(0)).doubleValue());

      conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE, true, false,
                         "3.5", "1.5", "5.5", "2.5", "4.5");
      lo = ((ConditionItem) conds.getConditionItem(0)).getCondition();
      hi = ((ConditionItem) conds.getConditionItem(2)).getCondition();
      assertEquals(1.5, ((Number) lo.getValue(0)).doubleValue(), 1E-8);
      assertEquals(5.5, ((Number) hi.getValue(0)).doubleValue(), 1E-8);
      assertTrue(((Number) lo.getValue(0)).doubleValue() < 1.5);
      assertTrue(((Number) hi.getValue(0)).doubleValue() > 5.5);
   }

   // ---- a decimal with more digits than a double holds is selected by its exact value

   private static final String[] LONG_DECIMALS = {
      "0.12345678901234567891", "1.23456789012345678", "123456789012.345678",
      "0.123456789012345678", "-0.12345678901234567891", "1.00000000000000000001",
      "1.99999999999999999999", "7.10000000000000000001", "0.30000000000000000007",
      "12345678901234567.8", "1.2345678901234567890123456789" };

   @Test
   void decimalOfMoreThanSeventeenDigitsIsTheExactDecimal() {
      for(String dtype : new String[] { XSchema.DOUBLE, XSchema.DECIMAL }) {
         for(String v : LONG_DECIMALS) {
            Condition cond = decimalCondition(dtype, false, v);
            BigDecimal exact = new BigDecimal(v);
            assertEquals(XCondition.EQUAL_TO, cond.getOperation(), dtype + v);
            assertEquals(1, cond.getValueCount(), dtype + v);
            assertEquals(exact, cond.getValue(0), dtype + v);
            assertTrue(cond.evaluate(exact), dtype + v);
            assertTrue(cond.evaluate(new BigDecimal(v + "0")), dtype + v);

            // the neighbours at the last digit of the text are not selected, a double cannot
            // tell them apart (the double of the text is the same for all three)
            BigDecimal step = BigDecimal.ONE.movePointLeft(exact.scale());
            assertFalse(cond.evaluate(exact.add(step)), dtype + v + " up");
            assertFalse(cond.evaluate(exact.subtract(step)), dtype + v + " down");
         }
      }
   }

   @Test
   void decimalOfMeasureIsExactToo() {
      Condition cond = decimalCondition(XSchema.DOUBLE, true, "0.12345678901234567891");
      assertEquals(new BigDecimal("0.12345678901234567891"), cond.getValue(0));
      assertEquals(XCondition.EQUAL_TO, cond.getOperation());
   }

   @Test
   void seventeenDigitsAndFewerKeepTheDoublePath() {
      // the double text of a double has at most 17 digits, these never became a BigDecimal
      for(String v : new String[] { "0.12345678901234568", "1.2345678901234567",
                                    "1.2345678901234567E11", "0.30000000000000004",
                                    "2.5", "0.1", "123456.7891", "1.0000001", "1.9999999",
                                    "0.1000000000000000000000" })
      {
         for(String dtype : new String[] { XSchema.DOUBLE, XSchema.DECIMAL }) {
            Condition cond = decimalCondition(dtype, false, v);
            double d = Double.parseDouble(v);
            assertTrue(cond.evaluate(d), dtype + v);

            // a fraction is bounded by the double of the text as before
            if(d != Math.rint(d)) {
               assertTrue(cond.getValue(0) instanceof Double, dtype + v);
               assertEquals(d, ((Number) cond.getValue(0)).doubleValue(), dtype + v);
            }
         }
      }
   }

   @Test
   void longTextOfOtherTypesIsNotChanged() {
      // an integer / string column is not a decimal
      for(String dtype : new String[] { XSchema.STRING, XSchema.LONG }) {
         ConditionList conds = conditions(dtype, VSSelection.NONE_RANGE, false, false,
                                          "123456789012345678");
         Condition cond = conds.getConditionItem(0).getCondition();
         assertFalse(cond.getValue(0) instanceof BigDecimal, dtype);
      }
   }

   @Test
   void logicalRangeOfLongDecimalsIsExact() {
      ConditionList conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE, false, false,
                                       "0.12345678901234567891", "0.12345678901234567893");
      assertEquals(new BigDecimal("0.12345678901234567891"),
                   conds.getConditionItem(0).getCondition().getValue(0));
      assertEquals(new BigDecimal("0.12345678901234567893"),
                   conds.getConditionItem(2).getCondition().getValue(0));
      assertTrue(evaluate(conds, new BigDecimal("0.12345678901234567892")));
      assertFalse(evaluate(conds, new BigDecimal("0.12345678901234567890")));
      assertFalse(evaluate(conds, new BigDecimal("0.12345678901234567894")));

      // one value
      conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE, false, false,
                         "0.12345678901234567891");
      assertEquals(new BigDecimal("0.12345678901234567891"),
                   conds.getConditionItem(0).getCondition().getValue(0));
      assertFalse(evaluate(conds, new BigDecimal("0.12345678901234567892")));
   }

   private Condition decimalCondition(String dtype, boolean measure, String value) {
      ConditionList conds = conditions(dtype, VSSelection.NONE_RANGE, measure, false, value);
      return conds.getConditionItem(0).getCondition();
   }

   private boolean evaluate(ConditionList conds, Object value) {
      boolean result = true;

      for(int i = 0; i < conds.getSize(); i += 2) {
         // the items are joined by AND (or a single item)
         Condition cond = conds.getConditionItem(i).getCondition();
         result = result && cond.evaluate(value);
      }

      return result;
   }

   private Condition pointCondition(String value, boolean floatCell, boolean measure) {
      ConditionList conds = conditions(XSchema.DOUBLE, VSSelection.NONE_RANGE, measure, floatCell,
                                       value);
      return ((ConditionItem) conds.getConditionItem(0)).getCondition();
   }

   private ConditionList conditions(String dtype, int range, boolean measure, boolean floatCell,
                                    String... values)
   {
      ColumnSelection columns = new ColumnSelection();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "DEC"));
      col.setDataType(dtype);
      columns.addAttribute(col);

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      String name;

      if(measure) {
         VSChartAggregateRef agg = new VSChartAggregateRef();
         agg.setColumnValue("DEC");
         agg.setFormulaValue("Sum");
         info.addYField(agg);
         name = agg.getFullName();
      }
      else {
         VSChartDimensionRef dim = new VSChartDimensionRef();
         dim.setGroupColumnValue("DEC");
         dim.setDataType(dtype);
         info.addXField(dim);
         name = "DEC";
      }

      info.update(new Viewsheet(), columns, false, null, null, null);

      ChartVSAssemblyInfo ainfo = new ChartVSAssemblyInfo();
      ainfo.setVSChartInfo(info);

      VSSelection selection = new VSSelection();
      selection.setRange(range);

      for(String value : values) {
         VSPoint point = new VSPoint();
         VSFieldValue pair = new VSFieldValue(name, value);
         pair.setFloatData(floatCell);
         point.addValue(pair);
         selection.addPoint(point);
      }

      ConditionList conds = ainfo.getConditionList(selection, columns);
      assertNotNull(conds);
      return conds;
   }
}
