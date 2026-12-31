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
package inetsoft.web.composer.vs.kpicard;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.script.viewsheet.TextVSAScriptable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;

import java.util.List;

/**
 * Where the preview of a card that is being edited gets its data, and runs its expressions. The
 * draft isn't in the dashboard, whose card of the same name has other settings and values.
 */
final class KpiCardDraftReader {
   private KpiCardDraftReader() {
   }

   /**
    * Reads the data of the draft. The place for the card's queries: until they are there, sample
    * values show every piece.
    */
   static KpiCardData read(ViewsheetSandbox box, TextVSAssembly draft) throws Exception {
      return KpiCardData.sample(info(draft).getKpiCard());
   }

   /**
    * @return the values to run after the data is read.
    */
   static List<DynamicValue> values(TextVSAssembly draft) {
      return info(draft).getTitleDynamicValues();
   }

   /**
    * Runs one value of the draft, whose expression reads {@code card} and {@code field} from it.
    */
   static void execute(ViewsheetSandbox box, TextVSAssembly draft, DynamicValue value)
      throws Exception
   {
      if(!VSUtil.isScriptValue(value.getDValue())) {
         box.executeDynamicValues(draft.getName(), List.of(value));
         return;
      }

      TextVSAScriptable scriptable = new TextVSAScriptable(box) {
         @Override
         protected VSAssembly getVSAssembly(String assembly) {
            return draft;
         }
      };
      scriptable.setAssembly(draft.getName());
      value.setRValue(null);
      value.setRValue(box.getScope().execute(value.getDValue().substring(1), scriptable, false));
   }

   private static TextVSAssemblyInfo info(TextVSAssembly draft) {
      return (TextVSAssemblyInfo) draft.getVSAssemblyInfo();
   }
}
