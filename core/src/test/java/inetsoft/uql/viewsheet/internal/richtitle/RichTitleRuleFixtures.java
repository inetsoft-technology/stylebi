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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.schema.XSchema;

/**
 * Builders for run highlight rules in tests.
 */
public final class RichTitleRuleFixtures {
   private RichTitleRuleFixtures() {
   }

   /**
    * A rule named {@code name} with one condition on the driver. Values go in as given.
    */
   public static RunHighlight rule(String name, String type, int op, Object... values) {
      AssetCondition condition = new AssetCondition(type);
      condition.setOperation(op);

      for(Object value : values) {
         condition.addValue(value);
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(RunHighlightGroup.driverRef(type), condition, 0));
      RunHighlight rule = new RunHighlight();
      rule.setName(name);
      rule.setConditionGroup(list);
      return rule;
   }

   /**
    * The seeded pair of a badge: {@code Driver > 0} and {@code Driver < 0}, in tones.
    */
   public static RunHighlightGroup pair(Polarity polarity) {
      boolean better = polarity == Polarity.HIGHER_BETTER;
      RunHighlight up = rule(better ? "Better" : "Worse", XSchema.DOUBLE,
                             XCondition.GREATER_THAN, 0.0);
      RunHighlight down = rule(better ? "Worse" : "Better", XSchema.DOUBLE,
                               XCondition.LESS_THAN, 0.0);
      tone(up, better ? Tone.GOOD : Tone.BAD);
      tone(down, better ? Tone.BAD : Tone.GOOD);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(up.getName(), up);
      group.addHighlight(down.getName(), down);
      return group;
   }

   private static void tone(RunHighlight rule, Tone tone) {
      rule.setRunForeground(RunColor.tone(tone));
      rule.setRunBackground(RunColor.tone(tone));
   }
}
