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
package inetsoft.report;

import inetsoft.report.lens.CalcTableLens;
import inetsoft.report.internal.table.RuntimeCalcTableLens;
import inetsoft.report.internal.binding.OrderInfo;
import inetsoft.report.internal.binding.SimpleNamedGroupInfo;
import inetsoft.report.internal.binding.TopNInfo;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.script.formula.FormulaFunctions;
import inetsoft.report.script.formula.NamedCellRange;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.viewsheet.CalcTableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.script.graal.GraalJavaScriptEnv;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.CalcGroup;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression guard for #75747 / #75801: converting a crosstab to a freehand table
 * generates a {@code toList(data['Col'], ...)} expression per row/column GROUP cell,
 * where "Col" is the physical column name backing the regenerated crosstab's data.
 * {@code LayoutTool.getGroupColumnName()} decides that name from a cell binding's
 * value, which can hold either the physical column name or the dimension's display
 * full name (e.g. "None(Month(ndate))") depending on how the dimension was bound.
 * Guessing wrong collapses the group cell's expansion to zero rows (#75747), and
 * "fixing" it by always stripping the wrapper breaks dimensions whose physical
 * column genuinely is named with its display form, such as "Year(Date)" (#75801).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class LayoutToolTest {
   @Test
   void usesRawValueWhenItIsAlreadyTheOuterDateDimensionsPhysicalColumn() throws Exception {
      // #75801 (CroTable7): "Year(Date)" is a sole/outer date GROUP dimension whose
      // crosstab column is genuinely named with its display form -- must be used as-is.
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         { "Year(Date)", "Sum(Total)" },
         { "2022", 100.0 }
      });

      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, "Year(Date)");
      assertEquals("Year(Date)", getGroupColumnName(base, cell));
   }

   @Test
   void unwrapsDisplayNameForNestedDateDimension() throws Exception {
      // #75747 (GroupAndTab): "None(Month(ndate))" is the display full name for a
      // date dimension nested under another group; the crosstab's actual column is
      // the unwrapped "Month(ndate))".
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         { "state", "Month(ndate)", "Sum(eid)" },
         { "Others", "2022-01", 5.0 }
      });

      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, "None(Month(ndate))");
      assertEquals("Month(ndate)", getGroupColumnName(base, cell));
   }

   @Test
   void unwrapsDisplayNameForMultipleNestedPassthroughDateDimensions() throws Exception {
      // #75801 (Special2): several nested date/passthrough dimensions, each whose
      // display full name must be unwrapped to its own physical column.
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         { "NDateTime", "NDate", "NTime", "Sum(x)" },
         { "2022-01-01", "2022-01-01", "10:00", 3.0 }
      });

      assertEquals("NDateTime", getGroupColumnName(base,
         new TableCellBinding(CellBinding.BIND_COLUMN, "None(NDateTime)")));
      assertEquals("NDate", getGroupColumnName(base,
         new TableCellBinding(CellBinding.BIND_COLUMN, "None(NDate)")));
      assertEquals("NTime", getGroupColumnName(base,
         new TableCellBinding(CellBinding.BIND_COLUMN, "None(NTime)")));
   }

   @Test
   void returnsRawValueUncheckedWhenBaseIsNull() throws Exception {
      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, "None(Month(ndate))");
      assertEquals("None(Month(ndate))", getGroupColumnName(null, cell));
   }

   @Test
   void returnsRawValueWhenNeitherFormMatchesAnyColumn() throws Exception {
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         { "unrelated_column" },
         { "x" }
      });

      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, "None(Month(ndate))");
      assertEquals("None(Month(ndate))", getGroupColumnName(base, cell));
   }

   // escapeColName (#75665): ? @ { } , = ; & and ' get a leading backslash, nothing else does.
   private static final String BS = String.valueOf((char) 92);

   @ParameterizedTest
   @ValueSource(strings = { "?", "@", "{", "}", ",", "=", ";", "&", "'" })
   void escapeColNameEscapesEachSpecialCharacter(String special) throws Exception {
      assertEquals("a" + BS + special + "b", escapeColName("a" + special + "b"));
   }

   @Test
   void escapeColNameLeavesOtherNamesUntouched() throws Exception {
      assertEquals("YYYY" + BS + ", MMM D", escapeColName("YYYY, MMM D"));
      assertEquals("a b", escapeColName("a b"));
      assertEquals("", escapeColName(""));
      assertEquals("年度" + BS + ",金额", escapeColName("年度,金额"));
      assertEquals("say \"hi\"", escapeColName("say \"hi\""));
      // surrogate pair (U+20000) and CJK without specials are unchanged
      assertEquals("𠀀年度", escapeColName("𠀀年度"));
   }

   // #81085: getFieldNameByScript() must return the whole, real column name (the caller matches it
   // against the table's columns) for every character escapeColName escapes, not only ' and ].
   @ParameterizedTest
   @ValueSource(strings = { "plain", "a]b", "a'b", "a']b", "Sales ['USD']", "a@b", "a,b", "a?b",
                            "a{b}", "a=b;c&d", "a'@']b", "a:b", "Qty (units)", "say \"hi\"",
                            "a b", "年度,金额" })
   void getFieldNameByScriptKeepsAWholeColumnName(String name) throws Exception {
      String script = "data['" + escapeColName(name) + "@g:$g']";
      assertEquals(name, LayoutTool.getFieldNameByScript(script));
   }

   @Test
   void getFieldNameByScriptWithoutGroupAndNonDataScript() throws Exception {
      assertEquals("a']b", LayoutTool.getFieldNameByScript("data['" + escapeColName("a']b") + "']"));
      assertEquals(null, LayoutTool.getFieldNameByScript("foo"));
      assertEquals(null, LayoutTool.getFieldNameByScript(null));
   }

   // #82472: a name inside a data['...'] literal is escaped for NamedCellRange, then for JavaScript.
   @ParameterizedTest
   @ValueSource(strings = { "plain", "a@b", "who?", "a;b", "x=y;z", "a,b", "O'Brien", "a^_^b",
                            "back\\slash", "end\\", "a\\@b", "v a{b}&c", "say \"hi\"" })
   void escapeColNameInLiteralSurvivesJavaScriptAndNamedCellRange(String name) throws Exception {
      String literal = escapeColNameInLiteral(name);
      // what the JavaScript engine makes of the literal is the text NamedCellRange parses
      assertEquals(name, new NamedCellRange(evalLiteral(literal) + "@g:$g").getColumn());
      assertEquals(name, LayoutTool.getFieldNameByScript("data['" + literal + "@g:$g']"));
      assertEquals(name, LayoutTool.getFieldNameByScript("data['" + literal + "']"));
   }

   @Test
   void escapeColNameInLiteralWritesTheTwoLayers() throws Exception {
      assertEquals("a" + BS + BS + "@b", escapeColNameInLiteral("a@b"));
      assertEquals("a" + BS + BS + BS + BS + "b", escapeColNameInLiteral("a" + BS + "b"));
      assertEquals("a" + BS + BS + "^_" + BS + BS + "^b", escapeColNameInLiteral("a^_^b"));
      assertEquals("O" + BS + "'Brien", escapeColNameInLiteral("O'Brien"));
      assertEquals("plain name", escapeColNameInLiteral("plain name"));
   }

   // the text written before #82472 (one backslash before the specials) is still read back
   @ParameterizedTest
   @ValueSource(strings = { "a@b", "a,b", "a?b", "a;b", "O'Brien", "plain" })
   void oldSingleBackslashFormatIsStillReadBack(String name) throws Exception {
      String old = "data['" + escapeColName(name) + "@g:$g']";
      assertEquals(name, LayoutTool.getFieldNameByScript(old));
      assertEquals(name, getGroupName("toList(data['" + escapeColName(name) + "'],'sort=asc')",
                                      "data"));
   }

   @ParameterizedTest
   @ValueSource(strings = { "plain", "a@b", "who?", "a;b", "x=y;z", "a,b", "O'Brien", "a^_^b",
                            "back\\slash", "end\\" })
   void getGroupNameReadsTheGroupFromTheScript(String name) throws Exception {
      String script = "toList(data['" + escapeColNameInLiteral(name) + "'],'sort=asc')";
      assertEquals(name, getGroupName(script, "data"));
   }

   /** The text a JavaScript string literal evaluates to: two backslashes to one, and a quote kept. */
   private static String evalLiteral(String literal) {
      StringBuilder buf = new StringBuilder();

      for(int i = 0; i < literal.length(); i++) {
         char c = literal.charAt(i);

         if(c == BS_CHAR && i + 1 < literal.length() &&
            (literal.charAt(i + 1) == BS_CHAR || literal.charAt(i + 1) == (char) 39 ||
             literal.charAt(i + 1) == (char) 34))
         {
            c = literal.charAt(++i);
         }

         buf.append(c);
      }

      return buf.toString();
   }

   private static final char BS_CHAR = (char) 92;

   // escapeOptionColName (#82487): the text is the content of a single quoted script literal, that
   // the option parser reads again. Three backslashes + quote and two backslashes + c reach the
   // option parser as \' and \c; nothing else is doubled.
   @ParameterizedTest
   @ValueSource(strings = { ",", "\"", "(", ")" })
   void escapeOptionColNameEscapesEachSpecialCharacterTwice(String special) {
      assertEquals("a" + BS + BS + special + "b", LayoutTool.escapeOptionColName("a" + special + "b"));
   }

   @Test
   void escapeOptionColNameEscapesAnApostropheForTheLiteralAndTheOptions() {
      assertEquals("O" + BS + BS + BS + "'Brien", LayoutTool.escapeOptionColName("O'Brien"));
   }

   @Test
   void escapeOptionColNameKeepsNestedParenthesesAndEscapesUnpairedOnes() {
      assertEquals("Year(Date)", LayoutTool.escapeOptionColName("Year(Date)"));
      assertEquals("a(b)c", LayoutTool.escapeOptionColName("a(b)c"));
      assertEquals("x" + BS + BS + ")y" + BS + BS + "(z",
                   LayoutTool.escapeOptionColName("x)y(z"));
      assertEquals(BS + BS + "(x", LayoutTool.escapeOptionColName("(x"));
   }

   @Test
   void escapeOptionColNameEscapesTheOtherMarkersLikeEscapeColName() throws Exception {
      for(String name : new String[] { "a?b", "a@b", "a{b}", "a=b;c&d", "a:b", "[x", "100%",
                                       "a|b", "plain", "a b", "", "年度" })
      {
         assertEquals(escapeColName(name), LayoutTool.escapeOptionColName(name), name);
      }

      assertNull(LayoutTool.escapeOptionColName(null));
   }

   private static GroupRef group(String name) {
      ColumnRef col = new ColumnRef(new AttributeRef(name));
      col.setDataType(XSchema.STRING);
      GroupRef group = new GroupRef(col);
      group.setOrderInfo(new OrderInfo());
      return group;
   }

   private static TopNInfo topN(boolean others) {
      TopNInfo topn = new TopNInfo();
      topn.setTopN(3);
      topn.setTopNSummaryCol(0);
      topn.setOthers(others);
      return topn;
   }

   private static String groupCond(GroupRef group, boolean subtopn) {
      return LayoutTool.createGroupCond(new CalcGroup[] { group }, new String[] { "g" }, 0, 1,
                                        subtopn);
   }

   private static String groupExpression(GroupRef group) {
      return LayoutTool.createGroupExpression(
         new CalcGroup[] { group }, new String[] { "g" }, 0, null, "data", null, null, null,
         null, null, null, null, false);
   }

   // Bug #83528: a generated group cell sorts strings as they are, as a crosstab does
   @Test
   void aGeneratedStringGroupCarriesTheUntrimmedSortOption() {
      String exp = groupExpression(group("g"));
      assertTrue(exp.startsWith("toList("), exp);
      assertTrue(exp.endsWith("mergeblank=true," + FormulaFunctions.UNTRIMMED_SORT + "=true')"),
                 exp);

      GroupRef named = group("g");
      SNamedGroupInfo info = new SimpleNamedGroupInfo();
      info.setGroupValue("Coast", new ArrayList<>(List.of("East")));
      named.getOrderInfo().setNamedGroupInfo(info);
      named.getOrderInfo().setOthers(OrderInfo.GROUP_OTHERS);
      String mapExp = groupExpression(named);
      assertTrue(mapExp.startsWith("mapList("), mapExp);
      assertTrue(mapExp.contains(FormulaFunctions.UNTRIMMED_SORT + "=true"), mapExp);
   }

   @Test
   void aGeneratedDateGroupHasNoUntrimmedSortOption() {
      ColumnRef col = new ColumnRef(new AttributeRef("g"));
      col.setDataType(XSchema.DATE);
      GroupRef date = new GroupRef(col);
      OrderInfo order = new OrderInfo();
      order.setInterval(2, DateRangeRef.YEAR_INTERVAL);
      date.setOrderInfo(order);
      String exp = groupExpression(date);
      assertFalse(exp.contains(FormulaFunctions.UNTRIMMED_SORT), exp);
      assertFalse(exp.contains(FormulaFunctions.MERGE_BLANK), exp);
   }

   private static Set<?> groupKeys(String cond) throws Exception {
      NamedCellRange range = new NamedCellRange("col" + cond);
      Field field = NamedCellRange.class.getDeclaredField("groupspecs");
      field.setAccessible(true);
      return ((Map<?, ?>) field.get(range)).keySet();
   }

   @Test
   void createGroupCondForOneGroupIsTheQualifierOfThatGroup() {
      assertEquals("@region:$region", LayoutTool.createGroupCond(
         new CalcGroup[] { group("region") }, new String[] { "region" }, 0, 1, false));
   }

   @Test
   void createGroupCondListsTheGroupsOfTheRangeInOrder() {
      CalcGroup[] groups = { group("a"), group("b") };
      String[] cells = { "a", "b" };
      assertEquals("@a:$a;b:$b", LayoutTool.createGroupCond(groups, cells, 0, 2, false));
      // control: only the groups of the range are listed
      assertEquals("@b:$b", LayoutTool.createGroupCond(groups, cells, 1, 2, false));
   }

   @Test
   void createGroupCondIsEmptyForAnEmptyRangeOrNoGroups() {
      CalcGroup[] groups = { group("a"), group("b") };
      String[] cells = { "a", "b" };
      assertEquals("", LayoutTool.createGroupCond(groups, cells, 1, 1, false));
      assertEquals("", LayoutTool.createGroupCond(null, cells, 1, 1, false));
      assertEquals("", LayoutTool.createGroupCond(null, cells, 0, 2, false));
   }

   @ParameterizedTest
   @ValueSource(strings = { "a?b", "a@b", "a{b", "a}b", "a,b", "a=b", "a;b", "a&b", "a'b", "a:b",
                            "a^_^b", "a\\b", "end\\" })
   void createGroupCondQualifierParsesBackToTheGroupName(String name) throws Exception {
      // the qualifier is the text inside a data['...'] literal: JavaScript reads it first
      assertEquals(Set.of(name), groupKeys(evalLiteral(groupCond(group(name), false))));
   }

   // pinned current behavior: the sub-top-N expression lists the group by its row value
   @Test
   void createGroupCondPinsTheSubTopNInGroupsExpression() {
      GroupRef group = group("g");
      group.setTopN(topN(false));
      String cond = groupCond(group, true);
      assertTrue(cond.endsWith("inGroups([\"g\",rowValue[\"g\"]], \"Others \")"), cond);
   }

   // pinned current behavior of a top-N group with Others. The group lists a null and an empty
   // string as one blank group (Bug #82990), so a null and an empty string also compare equal
   @Test
   void createGroupCondPinsTheTopNOthersExpression() {
      GroupRef group = group("g");
      group.setTopN(topN(true));
      String cond = groupCond(group, false);
      assertTrue(cond.startsWith("?("), cond);
      assertTrue(cond.contains("inArrayBlankMerged($g[\"*\"], rowValue[\"g\"])"), cond);
      // the Others branch selects the rows that are NOT in the top-N list
      assertTrue(cond.contains("\"Others \" ? !inArrayBlankMerged($g[\"*\"], rowValue[\"g\"]) : "),
                 cond);
      assertTrue(cond.endsWith(" : (rowValue[\"g\"] == $g[\".\"] || " +
                               "isBlankPair(rowValue[\"g\"], $g[\".\"])))"), cond);
   }

   // control of the test above: a top-N group without Others adds neither the Others branch nor
   // the sub-top-N expression
   @Test
   void createGroupCondOfATopNGroupWithoutOthersHasNoOthersBranch() {
      GroupRef group = group("g");
      group.setTopN(topN(false));
      assertEquals("@g:$g", groupCond(group, false));
   }

   // the Others group of a top-N is handled by its own branch; the sub-top-N expression is only
   // added for a top-N group without Others
   @Test
   void createGroupCondDoesNotAddTheSubTopNExpressionForATopNGroupWithOthers() {
      GroupRef group = group("g");
      group.setTopN(topN(true));
      String cond = groupCond(group, true);
      assertFalse(cond.contains("inGroups("), cond);
      assertTrue(cond.contains("\"Others \" ? !inArrayBlankMerged($g[\"*\"], rowValue[\"g\"]) : "),
                 cond);
   }

   @Test
   void createGroupCondAddsTheSubTopNExpressionForATopNGroupWithoutOthers() {
      GroupRef group = group("g");
      group.setTopN(topN(false));
      String cond = groupCond(group, true);
      assertTrue(cond.startsWith("@g:$g"), cond);
      assertTrue(cond.contains("inGroups("), cond);
      assertFalse(cond.contains("inArray("), cond);
   }

   @Test
   void createGroupCondEscapesADoubleQuoteInTheCellNameOfTheInGroupsPart() {
      GroupRef group = group("g");
      group.setTopN(topN(false));
      String cond = LayoutTool.createGroupCond(new CalcGroup[] { group },
                                               new String[] { "a\"b" }, 0, 1, true);
      assertTrue(cond.contains("inGroups([\"a\\\"b\",rowValue[\"g\"]]"), cond);
   }

   // pinned current behavior of a date group on a part level
   @Test
   void createGroupCondPinsTheToListExpressionOfADateGroup() throws Exception {
      ColumnRef col = new ColumnRef(new AttributeRef("d"));
      col.setDataType(XSchema.DATE);
      GroupRef group = new GroupRef(col);
      OrderInfo order = new OrderInfo();
      order.setInterval(1, DateRangeRef.MONTH_OF_YEAR_PART);
      group.setOrderInfo(order);
      String cond = groupCond(group, false);
      assertEquals("@=toList(rowValue[\"d\"], \"date=month\"):$g", cond);
      assertEquals(1, groupKeys(cond).size());
   }

   // pinned current behavior of a date group at year level
   @Test
   void createGroupCondPinsTheRoundDateExpressionOfAYearLevelDateGroup() throws Exception {
      ColumnRef col = new ColumnRef(new AttributeRef("d"));
      col.setDataType(XSchema.DATE);
      GroupRef group = new GroupRef(col);
      OrderInfo order = new OrderInfo();
      order.setInterval(1, DateRangeRef.YEAR_INTERVAL);
      group.setOrderInfo(order);
      String cond = groupCond(group, false);
      assertEquals("@=toList(rowValue[\"d\"], \"rounddate=year,interval=1.0\"):$g", cond);
      assertEquals(1, groupKeys(cond).size());
   }

   // Bug #82916: the rowValue[..] read of the group column, in the group spec (named group, date
   // group with an interval) or in the condition (Top N with Others, sub-top-N inGroups), must not
   // hold a '?', ';' or '@' that NamedCellRange takes for a marker of the range.
   @ParameterizedTest
   @ValueSource(strings = { "?", "a?b", "?x", "a;b", "a@b", "a@b?c;d" })
   void createGroupCondKeepsTheMarkersOfTheColumnNameOutOfTheRowValueRead(String name)
      throws Exception
   {
      GroupRef named = group(name);
      SNamedGroupInfo info = new SimpleNamedGroupInfo();
      info.setGroupValue("Coast", new ArrayList<>(List.of("East")));
      named.getOrderInfo().setNamedGroupInfo(info);
      named.getOrderInfo().setOthers(OrderInfo.GROUP_OTHERS);

      GroupRef others = group(name);
      others.setTopN(topN(true));
      GroupRef subTopN = group(name);
      subTopN.setTopN(topN(false));

      ColumnRef col = new ColumnRef(new AttributeRef(name));
      col.setDataType(XSchema.DATE);
      GroupRef date = new GroupRef(col);
      OrderInfo order = new OrderInfo();
      order.setInterval(2, DateRangeRef.YEAR_INTERVAL);
      date.setOrderInfo(order);

      Map<String, String> conds = Map.of(
         "named", groupCond(named, false), "top N with Others", groupCond(others, false),
         "sub-top-N", groupCond(subTopN, true), "date interval 2", groupCond(date, false));

      for(Map.Entry<String, String> e : conds.entrySet()) {
         String cond = e.getValue();
         assertTrue(cond.contains("rowValue["), e.getKey() + ": " + cond);
         NamedCellRange range = new NamedCellRange("col" + evalLiteral(cond));
         assertEquals("col", range.getColumn(), e.getKey() + ": " + cond);
         // the read must still be of this column: decode every rowValue[..] back to the name
         List<String> reads = rowValueNames(evalLiteral(cond));
         assertFalse(reads.isEmpty(), e.getKey() + ": " + cond);
         assertEquals(cond.split("rowValue\\[", -1).length - 1, reads.size(),
                      e.getKey() + ": every rowValue read is decodable: " + cond);
         reads.forEach(read -> assertEquals(name, read, e.getKey() + ": " + cond));
      }

      assertEquals(1, groupKeys(evalLiteral(conds.get("named"))).size());
      assertEquals(1, groupKeys(evalLiteral(conds.get("date interval 2"))).size());
   }

   /**
    * The column names read by the rowValue[..] expressions of a condition, decoded from a
    * String.fromCharCode(..) argument or a plain double-quoted literal.
    */
   private static List<String> rowValueNames(String cond) {
      List<String> names = new ArrayList<>();
      java.util.regex.Matcher m = java.util.regex.Pattern.compile(
         "rowValue\\[(?:String\\.fromCharCode\\(([0-9,]+)\\)|\"([A-Za-z0-9 _.-]*)\")\\]").matcher(cond);

      while(m.find()) {
         if(m.group(1) != null) {
            StringBuilder buf = new StringBuilder();

            for(String code : m.group(1).split(",")) {
               buf.append((char) Integer.parseInt(code));
            }

            names.add(buf.toString());
         }
         else {
            names.add(m.group(2));
         }
      }

      return names;
   }

   @Test
   void everyGeneratedDateOptionIsAcceptedByToList() {
      java.util.Date date = new java.util.Date(1615790710000L);

      for(String option : LayoutTool.DATEOPT.values()) {
         assertDoesNotThrow(() -> FormulaFunctions.toList(new Object[] { date }, option), option);
      }
   }

   @Test
   void createGroupCondKeepsTheSecondGroupWhenOnlyTheFirstIsTopNOthers() {
      GroupRef first = group("g1");
      first.setTopN(topN(true));
      CalcGroup[] groups = { first, group("g2") };
      String cond = LayoutTool.createGroupCond(groups, new String[] { "g1", "g2" }, 0, 2, false);
      assertTrue(cond.startsWith("@g2:$g2?("), cond);
      assertTrue(cond.contains("$g1[\"*\"]"), cond);
      assertFalse(cond.contains("$g2[\"*\"]"), cond);
   }

   @Test
   void quoteValueKeepsPlainStringsAsLiteralsAndEncodesTheOthers() throws Exception {
      // #82483: the member values and names of a named group spec are in several escape contexts
      assertEquals("\"plain text-1.x_y\"", quoteValue("plain text-1.x_y"));
      assertEquals("\"\"", quoteValue(""));
      assertEquals("String.fromCharCode(97,39,98)", quoteValue("a'b"));
      assertEquals("String.fromCharCode(97,58,98,59,63,10,92,34)", quoteValue("a:b;?\n\\\""));
      assertEquals("String.fromCharCode(94,95,94)", quoteValue("^_^"));
      assertEquals("String.fromCharCode(55357,56832)", quoteValue("😀"));
      // other types keep their form
      assertEquals("Number(5)", quoteValue(5));
      assertEquals("Boolean(true)", quoteValue(true));
      assertEquals("new Date(0)", quoteValue(new java.util.Date(0)));
      assertEquals("String.fromCharCode(97,58),\"b\"", quoteValue(new String[] { "a:", "b" }));
   }

   private static String quoteValue(Object value) throws Exception {
      Method method = LayoutTool.class.getDeclaredMethod("quoteValue", Object.class);
      method.setAccessible(true);
      return (String) method.invoke(null, value);
   }

   private static String escapeColName(String name) throws Exception {
      Method method = LayoutTool.class.getDeclaredMethod("escapeColName", String.class);
      method.setAccessible(true);
      return (String) method.invoke(null, name);
   }

   private static String escapeColNameInLiteral(String name) throws Exception {
      Method method = LayoutTool.class.getDeclaredMethod("escapeColNameInLiteral", String.class);
      method.setAccessible(true);
      return (String) method.invoke(null, name);
   }

   private static String getGroupName(String cname, String var) throws Exception {
      Method method = LayoutTool.class.getDeclaredMethod("getGroupName", String.class, String.class);
      method.setAccessible(true);
      return (String) method.invoke(null, cname, var);
   }

   private static String getGroupColumnName(TableLens base, TableCellBinding cell) throws Exception {
      Method method = LayoutTool.class.getDeclaredMethod(
         "getGroupColumnName", TableLens.class, TableCellBinding.class);
      method.setAccessible(true);
      return (String) method.invoke(null, base, cell);
   }

   /**
    * Regression guard for the "[Ljava.lang.Object;@&lt;hash&gt;" defect: a plain
    * detail-grouping cell (no expand, no ancestor group), in the non-crosstab-supported
    * branch of createCalcBindingExpression, must be wrapped in none(...) the same way
    * its crosstab-supported sibling branch already wraps the identical DETAIL bType.
    * Without the wrapper, CalcTableLens/CellRange.getCollectionValue always returns a
    * raw Object[] for calc-table array lookups, and an unwrapped cell renders that
    * array's toString() instead of a scalar value.
    */
   @Test
   void wrapsPlainDetailCellExpressionInNoneToAvoidLeakingARawArray() throws Exception {
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         { "EMPLOYEE_ID" },
         { 5 },
         { 7 }
      });

      TableLayout layout = new TableLayout();
      layout.setColCount(1);
      TableDataDescriptor desc = base.getDescriptor();
      TableDataPath rpath = desc.getRowDataPath(0);
      BaseLayout.Region region = layout.new Region();
      region.setRowCount(1);
      layout.addRegion(rpath, region);

      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, "EMPLOYEE_ID");
      cell.setBType(TableCellBinding.DETAIL);
      layout.setCellBinding(0, 0, cell);

      Viewsheet viewsheet = new Viewsheet();
      CalcTableVSAssembly assembly = new CalcTableVSAssembly(viewsheet, "CalcTable1");
      assembly.setTableLayout(layout);
      viewsheet.addAssembly(assembly);

      Method method = LayoutTool.class.getDeclaredMethod("fillCalcTableLens",
         FormulaTable.class, TableLens.class, VariableTable.class, boolean.class);
      method.setAccessible(true);
      method.invoke(null, assembly, base, new VariableTable(), false);

      CalcTableLens clens = (CalcTableLens) assembly.getBaseTable();
      String exp = clens.getFormula(0, 0);
      assertTrue(exp != null && exp.startsWith("none("),
         "expected expression to be wrapped in none(...), was: " + exp);
   }



   /**
    * #79030: an explicit "_TABLE_ROOT_" row/column group (the only way to attach an
    * expanding group cell to the table root as an independent list) must survive the
    * default-group normalization done when the lens is built; an unknown name is still
    * reset, and merge groups are unchanged.
    */
   @Test
   void keepsRootGroupForRowAndColGroupButStillResetsUnknownNames() throws Exception {
      TableLayout layout = rootGroupLayout(2, TableCellBinding.EXPAND_V);
      TableCellBinding cell = (TableCellBinding) layout.getCellBinding(0, 1);
      cell.setRowGroup(CalcTableLens.ROOT_GROUP);
      cell.setColGroup(CalcTableLens.ROOT_GROUP);
      cell.setMergeRowGroup(CalcTableLens.ROOT_GROUP);
      cell.setMergeColGroup("NoSuchCell");
      TableCellBinding other = (TableCellBinding) layout.getCellBinding(0, 0);
      other.setRowGroup("NoSuchCell");
      other.setColGroup("NoSuchCell");

      CalcTableLens clens = fillLens(layout);

      assertEquals(CalcTableLens.ROOT_GROUP, clens.getRowGroup(0, 1));
      assertEquals(CalcTableLens.ROOT_GROUP, clens.getColGroup(0, 1));
      // the default group resolves to a concrete parent cell once the lens is built, so
      // assert the invalid names are gone rather than the literal default
      assertNotEquals(CalcTableLens.ROOT_GROUP, clens.getMergeRowGroup(0, 1));
      assertNotEquals("NoSuchCell", clens.getMergeColGroup(0, 1));
      assertNotEquals("NoSuchCell", clens.getRowGroup(0, 0));
      assertNotEquals("NoSuchCell", clens.getColGroup(0, 0));
   }

   @Test
   void buildTreeDoesNotRewriteRootGroupOnTheStoredLayout() {
      TableLayout layout = rootGroupLayout(2, TableCellBinding.EXPAND_V);
      TableCellBinding cell = (TableCellBinding) layout.getCellBinding(0, 1);
      cell.setRowGroup(CalcTableLens.ROOT_GROUP);

      LayoutTool.buildTree(layout);

      assertEquals(CalcTableLens.ROOT_GROUP, cell.getRowGroup());
   }

   /**
    * #79030: two expanding row-group cells side by side render as independent lists (row
    * count is the larger list) when the second is attached to the root, and as nested
    * groups (the product) when it keeps the default group.
    */
   @Test
   void rootRowGroupRendersIndependentListsInsteadOfTheProduct() {
      TableLayout layout = rootGroupLayout(2, TableCellBinding.EXPAND_V);
      ((TableCellBinding) layout.getCellBinding(0, 1)).setRowGroup(CalcTableLens.ROOT_GROUP);
      assertEquals(3, renderedRows(layout));

      layout = rootGroupLayout(2, TableCellBinding.EXPAND_V);
      assertEquals(6, renderedRows(layout));
   }

   @Test
   void rootColGroupRendersIndependentListsInsteadOfTheProduct() {
      TableLayout layout = rootGroupLayout(2, TableCellBinding.EXPAND_H);
      ((TableCellBinding) layout.getCellBinding(1, 0)).setColGroup(CalcTableLens.ROOT_GROUP);
      assertEquals(3, renderedCols(layout));

      layout = rootGroupLayout(2, TableCellBinding.EXPAND_H);
      assertEquals(6, renderedCols(layout));
   }

   private static int renderedRows(TableLayout layout) {
      return render(layout).getRowCount();
   }

   private static int renderedCols(TableLayout layout) {
      return render(layout).getColCount();
   }

   /** Fills the lens for the layout and evaluates it over the full A x B cross product. */
   private static RuntimeCalcTableLens render(TableLayout layout) {
      DefaultTableLens base = crossProductBase();
      CalcTableLens clens = fillLens(layout, base);
      GraalJavaScriptEnv env = new GraalJavaScriptEnv();
      env.init();
      CalcTableVSAssembly assembly = lastAssembly;
      assembly.setScriptEnv(env);
      assembly.setScriptTable(base);
      clens.setScriptTable(base);
      return clens.process();
   }

   private static CalcTableLens fillLens(TableLayout layout) {
      return fillLens(layout, crossProductBase());
   }

   private static CalcTableVSAssembly lastAssembly;

   private static CalcTableLens fillLens(TableLayout layout, DefaultTableLens base) {
      Viewsheet viewsheet = new Viewsheet();
      CalcTableVSAssembly assembly = new CalcTableVSAssembly(viewsheet, "CalcTable1");
      assembly.setTableLayout(layout);
      viewsheet.addAssembly(assembly);
      lastAssembly = assembly;
      LayoutTool.fillCalcTableLens(assembly, base, new VariableTable(), false);
      return (CalcTableLens) assembly.getBaseTable();
   }

   /** Column A has 3 distinct values, column B has 2, over all 6 combinations. */
   private static DefaultTableLens crossProductBase() {
      return new DefaultTableLens(new Object[][] {
         { "A", "B" },
         { "a1", "b1" }, { "a1", "b2" },
         { "a2", "b1" }, { "a2", "b2" },
         { "a3", "b1" }, { "a3", "b2" }
      });
   }

   /** Two group cells: side by side for EXPAND_V, stacked in one column for EXPAND_H. */
   private static TableLayout rootGroupLayout(int count, int expansion) {
      DefaultTableLens base = crossProductBase();
      TableLayout layout = new TableLayout();
      boolean vertical = expansion == TableCellBinding.EXPAND_V;
      layout.setColCount(vertical ? count : 1);
      TableDataPath rpath = base.getDescriptor().getRowDataPath(0);
      BaseLayout.Region region = layout.new Region();
      region.setRowCount(vertical ? 1 : count);
      layout.addRegion(rpath, region);

      String[] columns = { "A", "B" };
      String[] names = { "RG", "CG" };

      for(int i = 0; i < count; i++) {
         TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, columns[i]);
         cell.setBType(TableCellBinding.GROUP);
         cell.setExpansion(expansion);
         cell.setCellName(names[i]);
         layout.setCellBinding(vertical ? 0 : i, vertical ? i : 0, cell);
      }

      return layout;
   }
}
