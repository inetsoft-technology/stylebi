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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #85073, renaming a component must only change the script references to that component.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ComponentScriptRenamerTest {
   @BeforeEach
   void createViewsheet() {
      vs = new Viewsheet();
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "Text10.x = MyText1 + Text1_2",
      "a.Text1 = Viewsheet1.Text1 + Viewsheet1['Text1'] + a?.Text1",
      "// Text1\n/* Text1 */\nx = /Text1/.test(y)",
      "x = 'see Text1' + `Text1` + \"viewsheet['Text1']\"",
      "data['Text1'] + field['Text1'] + data.Text1 + field.Text1",
      "x = {Text1: 1, b: 2}",
      "appendRow('Text1', r); field['a'] == 'Text1'",
      "Viewsheet1.setInputSelectedObject('Text1', 1)",
      "thisParameter.Text1 + data['x']['Text1']",
      "selectedObject == 'Text1'",
      "Radio1.selectedObject == 'Text1'",
      "switch(state){case 'Text1': break;}",
      "x = ['Text1']",
      "parameter['Text1'] + parameter.Text1"
   })
   void keepsOtherText(String script) {
      assertEquals(script, rename("Text1", "Total", script));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '~', quoteCharacter = '^', value = {
      "Text1.visible = f(Text1) ~ Total.visible = f(Total)",
      "f(...Text1) + Text1['x'] ~ f(...Total) + Total['x']",
      "this.Text1 + this['Text1'] ~ this.Total + this['Total']",
      "viewsheet . Text1 + viewsheet?.Text1 ~ viewsheet . Total + viewsheet?.Total",
      "viewsheet?.['Text1'] + viewsheet[`Text1`] ~ viewsheet?.['Total'] + viewsheet[`Total`]",
      "viewsheet[\"Text1\"] + thisViewsheet.Text1 ~ viewsheet[\"Total\"] + thisViewsheet.Total",
      "x = `v: ${Text1.value}` ~ x = `v: ${Total.value}`",
      "setInputSelectedObject('Text1', 1) ~ setInputSelectedObject('Total', 1)",
      "tipView = 'Text1'; popComponent = \"Text1\" ~ tipView = 'Total'; popComponent = \"Total\"",
      "Chart1.tipView = x > 1 ? 'Text1' : 'B' ~ Chart1.tipView = x > 1 ? 'Total' : 'B'",
      "flyoverViews = ['B', 'Text1'] ~ flyoverViews = ['B', 'Total']",
      "event.name == 'Text1' || 'Text1' === event.name ~ event.name == 'Total' || 'Total' === event.name",
      "switch(event.name){case 'a': break; case 'Text1': break;} ~ " +
         "switch(event.name){case 'a': break; case 'Total': break;}",
      "^// don't\nText1.x = 1 /* Text1's */; Text1.y = 2^ ~ " +
         "^// don't\nTotal.x = 1 /* Text1's */; Total.y = 2^"
   })
   void renamesReferences(String script, String expected) {
      String renamed = rename("Text1", "Total", script);
      assertEquals(expected, renamed);
      assertEquals(expected, rename("Text1", "Total", renamed), "renaming twice");
   }

   @Test
   void renamesParameterOfInputOnly() {
      vs.addAssembly(new SliderVSAssembly(vs, "Total"));
      assertEquals(
         "parameter['Total'] + param.Total + viewsheet.parameter.Total + this.parameter['Total']",
         rename("Text1", "Total",
                "parameter['Text1'] + param.Text1 + viewsheet.parameter.Text1 + " +
                "this.parameter['Text1']"));
      assertEquals("parameter['My Input']",
                   rename("Total", "My Input", "parameter.Total"));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '~', quoteCharacter = '^', value = {
      "Slider1 ~ My Slider ~ field['a'] > $(Slider1) ~ field['a'] > $(My Slider)",
      "My Slider ~ Total ~ field['a'] > $(My Slider) ~ field['a'] > $(Total)",
      "Slider1 ~ Total ~ field['a'] = '$(Slider1)' ~ field['a'] = '$(Total)'",
      "Slider1 ~ Total ~ $(Slider1) + $(Slider10) + Slider1.value ~ " +
         "$(Total) + $(Slider10) + Total.value"
   })
   void renamesVariableOfInput(String oname, String nname, String script, String expected) {
      vs.addAssembly(new SliderVSAssembly(vs, nname));
      assertEquals(expected, rename(oname, nname, script));
   }

   @Test
   void keepsVariableOfOtherComponent() {
      vs.addAssembly(new TextVSAssembly(vs, "Total"));
      assertEquals("'$(Text1)'", rename("Text1", "Total", "'$(Text1)'"));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "Tab1.selectedObject", "viewsheet['Tab1'].selectedObject", "this.Tab1.selectedObject",
      "Chart1.tipView", "Text2.popComponent", "tipView", "popComponent", "(event.name)"
   })
   void renamesCaseOfSwitchOnName(String subject) {
      vs.addAssembly(new TabVSAssembly(vs, "Tab1"));
      String script = "switch(" + subject + ") { case 'a': f({}); break; case 'Text1': break; }";
      String expected = script.replace("'Text1'", "'Total'");

      // parentheses around the subject are not looked through
      assertEquals(subject.startsWith("(") ? script : expected,
                   rename("Text1", "Total", script));
   }

   @Test
   void renamesCaseOfSwitchInTabScript() {
      String script = "switch(selectedObject) { case 'Text1': break; }";
      assertEquals(script.replace("Text1", "Total"),
                   ComponentScriptRenamer.rename("Text1", "Total", script, vs, true));
      // selectedObject of another component is data
      assertEquals(script, rename("Text1", "Total", script));
   }

   @Test
   void renamesSelectedObjectOfTab() {
      vs.addAssembly(new TabVSAssembly(vs, "Tab1"));
      assertEquals(
         "Tab1.selectedObject == 'Total' && viewsheet['Tab1'].selectedObject != 'Total'",
         rename("Text1", "Total",
                "Tab1.selectedObject == 'Text1' && viewsheet['Tab1'].selectedObject != 'Text1'"));
      assertEquals("if(selectedObject == 'Total') {}",
                   ComponentScriptRenamer.rename("Text1", "Total",
                                                 "if(selectedObject == 'Text1') {}", vs, true));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '~', quoteCharacter = '^', value = {
      "My Chart ~ Trend ~ viewsheet['My Chart'].visible ~ viewsheet['Trend'].visible",
      "Sales ~ Net Income ~ Sales.value + SalesTotal + 'Sales by region' ~ " +
         "viewsheet['Net Income'].value + SalesTotal + 'Sales by region'",
      "Sales ~ Net Income ~ viewsheet.Sales + this?.Sales ~ " +
         "viewsheet['Net Income'] + this?.['Net Income']",
      "Sales ~ it's ~ Sales + viewsheet['Sales'] + viewsheet[\"Sales\"] ~ " +
         "viewsheet['it\\'s'] + viewsheet['it\\'s'] + viewsheet[\"it's\"]",
      "Sales ~ A-B ~ data['Sum(Sales)'] + field['Sales Rep'] + Sales ~ " +
         "data['Sum(Sales)'] + field['Sales Rep'] + viewsheet['A-B']",
      "a-B ~ c ~ a - B + viewsheet['a-B'] ~ a - B + viewsheet['c']",
      "销售 ~ 收入 ~ 销售额 + 销售.value ~ 销售额 + 收入.value"
   })
   void renamesByName(String oname, String nname, String script, String expected) {
      assertEquals(expected, rename(oname, nname, script));
   }

   @Test
   void renameAssemblyRewritesEveryScript() {
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      TextVSAssembly other = new TextVSAssembly(vs, "Other");
      vs.addAssembly(text);
      vs.addAssembly(other);

      final String script = "Text1.visible = Text10.visible;";
      vs.getViewsheetInfo().setOnInit(script);
      vs.getViewsheetInfo().setOnLoad(script);
      other.getVSAssemblyInfo().setScript(script);
      other.setTextValue("=Text1.value + viewsheet['Text1'].value + Text10.value");

      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression("Text1.value + Text10.value");
      Condition condition = new Condition();
      condition.addValue(value);
      ConditionList conditions = new ConditionList();
      conditions.append(new ConditionItem(new ExpressionRef(), condition, 0));
      other.setPreConditionList(conditions);

      vs.renameAssembly("Text1", "Total");

      final String expected = "Total.visible = Text10.visible;";
      assertEquals(expected, vs.getViewsheetInfo().getOnInit());
      assertEquals(expected, vs.getViewsheetInfo().getOnLoad());
      assertEquals(expected, other.getVSAssemblyInfo().getScript());
      assertEquals("=Total.value + viewsheet['Total'].value + Text10.value", other.getTextValue());
      assertEquals("Total.value + Text10.value", value.getExpression());
   }

   @Test
   void renameAssemblyRewritesSqlConditionVariable() {
      TextVSAssembly other = new TextVSAssembly(vs, "Other");
      vs.addAssembly(other);
      vs.addAssembly(new SliderVSAssembly(vs, "Slider1"));

      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.SQL);
      value.setExpression("$(Slider1)");
      Condition condition = new Condition();
      condition.addValue(value);
      ConditionList conditions = new ConditionList();
      conditions.append(new ConditionItem(new ExpressionRef(), condition, 0));
      other.setPreConditionList(conditions);

      vs.renameAssembly("Slider1", "My Slider");

      assertEquals("$(My Slider)", value.getExpression());
   }

   @Test
   void renamesCalcFieldScripts() {
      vs.addAssembly(new SliderVSAssembly(vs, "Total"));
      CalculateRef script = createCalcField("script", false);
      CalculateRef sql = createCalcField("sql", true);
      vs.addCalcField("Query1", script);
      vs.addCalcField("Query1", sql);

      VSObjectPropertyService service =
         Mockito.mock(VSObjectPropertyService.class, Mockito.CALLS_REAL_METHODS);
      ReflectionTestUtils.invokeMethod(service, "syncCalcFields", "Text1", "Total", vs);

      assertEquals("Total.value + MyText1.value + parameter.Total",
                   ((ExpressionRef) script.getDataRef()).getExpression());
      assertEquals("Text1.value + MyText1.value + parameter.Text1",
                   ((ExpressionRef) sql.getDataRef()).getExpression());
   }

   private CalculateRef createCalcField(String name, boolean sql) {
      ExpressionRef expression = new ExpressionRef();
      expression.setName(name);
      expression.setExpression("Text1.value + MyText1.value + parameter.Text1");
      CalculateRef calc = new CalculateRef();
      calc.setName(name);
      calc.setDataRef(expression);
      calc.setSQL(sql);
      return calc;
   }

   private String rename(String oname, String nname, String script) {
      return ComponentScriptRenamer.rename(oname, nname, script, vs);
   }

   private Viewsheet vs;
}
