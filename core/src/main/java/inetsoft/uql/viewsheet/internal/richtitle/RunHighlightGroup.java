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

import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;

import java.util.ArrayList;
import java.util.List;

/**
 * The highlight rules of a title run, stored as a highlight group of {@link RunHighlight}.
 */
public class RunHighlightGroup extends HighlightGroup {
   /**
    * The field name rule conditions are written against.
    */
   public static final String DRIVER = "Driver";

   /**
    * The condition field of a rule, typed for the driver's values.
    */
   public static ColumnRef driverRef(String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, DRIVER));
      ref.setDataType(type);
      return ref;
   }

   /**
    * @return the rules of the default level, in order.
    */
   public List<RunHighlight> getRules() {
      List<RunHighlight> rules = new ArrayList<>();

      for(String name : getNames()) {
         Highlight rule = getHighlight(name);

         if(rule instanceof RunHighlight) {
            rules.add((RunHighlight) rule);
         }
      }

      return rules;
   }

   /**
    * @return true if at least one rule has a condition.
    */
   public boolean hasRules() {
      for(RunHighlight rule : getRules()) {
         if(!rule.isConditionEmpty()) {
            return true;
         }
      }

      return false;
   }

   @Override
   protected Highlight createHighlight(String type) {
      return new RunHighlight();
   }

   @Override
   protected HighlightGroup newGroup() {
      return new RunHighlightGroup();
   }
}
