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
package inetsoft.report.composition.execution;

import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #85073, a script rewritten by a component rename must run in the script engine and give
 * the same result as before the rename.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ComponentRenameScriptExecutionTest {
   @ParameterizedTest
   @CsvSource(delimiter = '~', quoteCharacter = '^', value = {
      "Text1 ~ Total ~ Text1.value + '|' + Text10.value",
      "Text1 ~ My Total ~ Text1.value + viewsheet.Text1.value + this.Text1.value + viewsheet['Text1'].value",
      "Text1 ~ My Total ~ ^var x = 1\nText1.value^",
      "Text1 ~ Total ~ `${Text1.value}:${viewsheet[`Text1`].value}`",
      "Text1 ~ Total ~ var r = 'none'; switch(Tab1.selectedObject) { case 'Text1': r = 'hit'; } r",
      "Text1 ~ Total ~ var r = 'none'; switch(viewsheet['Tab1'].selectedObject) { case 'Text1': r = 'hit'; } r",
      "Slider1 ~ Amount ~ Slider1.selectedObject + parameter.Slider1 + parameter['Slider1'] + viewsheet.parameter.Slider1 + this.parameter['Slider1'] + param.Slider1",
      "Slider1 ~ My Amount ~ Slider1.selectedObject + parameter.Slider1 + parameter['Slider1'] + viewsheet.parameter.Slider1 + this.parameter['Slider1'] + param.Slider1"
   })
   void renamedScriptGivesSameResult(String oname, String nname, String script)
      throws Exception
   {
      Viewsheet original = createViewsheet();
      Object expected = execute(original, "Slider1", script);

      Viewsheet vs = createViewsheet();
      VSAssembly other = (VSAssembly) vs.getAssembly("Other");
      other.getVSAssemblyInfo().setScript(script);
      vs.renameAssembly(oname, nname);

      // as the composer does when it renames a child of a tab
      if("Text1".equals(oname)) {
         ((TabVSAssembly) vs.getAssembly("Tab1")).setSelectedValue(nname);
      }

      String slider = "Slider1".equals(oname) ? nname : "Slider1";

      assertEquals(expected, execute(vs, slider, other.getVSAssemblyInfo().getScript()));
   }

   private Viewsheet createViewsheet() {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.setValue("one");
      vs.addAssembly(text);
      TextVSAssembly text10 = new TextVSAssembly(vs, "Text10");
      text10.setValue("ten");
      vs.addAssembly(text10);
      vs.addAssembly(new TextVSAssembly(vs, "Other"));
      SliderVSAssembly slider = new SliderVSAssembly(vs, "Slider1");
      slider.setSelectedObject(7);
      vs.addAssembly(slider);
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      tab.setAssemblies(new String[] { "Text1", "Text10" });
      tab.setSelectedValue("Text1");
      vs.addAssembly(tab);
      return vs;
   }

   private Object execute(Viewsheet vs, String slider, String script) throws Exception {
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "rename", null);
      ViewsheetSandbox box =
         new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);

      try {
         // the value of an input is a parameter named after it
         box.getVariableTable().put(slider, 7);
         return box.getScope().execute(script, "Other");
      }
      finally {
         box.dispose();
      }
   }
}
