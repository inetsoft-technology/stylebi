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

import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;

import java.util.List;
import java.util.Objects;

/**
 * Whether a higher driver value is the good direction, used to seed a badge's rules.
 */
public enum Polarity {
   HIGHER_BETTER("higherBetter"),
   HIGHER_WORSE("higherWorse");

   Polarity(String name) {
      this.name = name;
   }

   /**
    * @return the name written to XML.
    */
   public String getName() {
      return name;
   }

   /**
    * @return the polarity of the name, ignoring case, or null for an unknown name.
    */
   public static Polarity of(String name) {
      for(Polarity polarity : values()) {
         if(polarity.name.equalsIgnoreCase(name)) {
            return polarity;
         }
      }

      return null;
   }

   /**
    * @return the pair of rules the dialog adds for the polarity: a driver above 0, then below 0.
    */
   public RunHighlightGroup seededRules() {
      RunHighlightGroup group = new RunHighlightGroup();
      seed(group, this == HIGHER_BETTER, XCondition.GREATER_THAN);
      seed(group, this != HIGHER_BETTER, XCondition.LESS_THAN);
      return group;
   }

   private static void seed(RunHighlightGroup group, boolean better, int operation) {
      AssetCondition condition = new AssetCondition(XSchema.DOUBLE);
      condition.setOperation(operation);
      condition.addValue(0.0);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(RunHighlightGroup.driverRef(XSchema.DOUBLE), condition, 0));
      RunHighlight rule = new RunHighlight();
      rule.setName(better ? "Better" : "Worse");
      rule.setConditionGroup(list);
      RunColor tone = RunColor.tone(better ? Tone.GOOD : Tone.BAD);
      rule.setRunForeground(tone);
      rule.setRunBackground(tone);
      group.addHighlight(rule.getName(), rule);
   }

   /**
    * @return true if the rules are the polarity's pair, unedited.
    */
   public boolean isSeeded(RunHighlightGroup group) {
      List<RunHighlight> pair = seededRules().getRules();
      List<RunHighlight> rules = group == null ? List.of() : group.getRules();

      if(rules.size() != pair.size()) {
         return false;
      }

      for(int i = 0; i < pair.size(); i++) {
         if(!isSameRule(pair.get(i), rules.get(i))) {
            return false;
         }
      }

      return true;
   }

   // a threshold may be an int until the title is saved and loaded, so numbers are compared
   private static boolean isSameRule(RunHighlight seeded, RunHighlight rule) {
      if(!Objects.equals(seeded.getName(), rule.getName()) || rule.getFont() != null ||
         !Objects.equals(seeded.getRunForeground(), rule.getRunForeground()) ||
         !Objects.equals(seeded.getRunBackground(), rule.getRunBackground()) ||
         rule.getConditionGroup() == null || rule.getConditionGroup().getSize() != 1)
      {
         return false;
      }

      ConditionItem item = rule.getConditionGroup().getConditionItem(0);
      Condition expected =
         (Condition) seeded.getConditionGroup().getConditionItem(0).getXCondition();
      return item != null && item.getXCondition() instanceof Condition condition &&
         expected.getOperation() == condition.getOperation() &&
         Objects.equals(expected.getType(), condition.getType()) &&
         !condition.isNegated() && !condition.isEqual() && condition.getValueCount() == 1 &&
         expected.getValue(0).equals(Tool.getData(XSchema.DOUBLE, condition.getValue(0)));
   }

   private final String name;
}
