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
package inetsoft.report.script.viewsheet;

import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.TitleProperty.*;

/**
 * A run of a rich title in a script.
 */
public class RichTitleRunScriptable extends RichTitleScriptable {
   RichTitleRunScriptable(RichTitleHost host, TitleRun run, String name) {
      super(host);
      this.id = run.getId();
      this.name = name;
      this.properties = propertiesOf(run);
   }

   private static List<TitleProperty> propertiesOf(TitleRun run) {
      if(run instanceof BadgeRun) {
         return BADGE;
      }

      return run instanceof TextRun ? TEXT : run instanceof SymbolRun ? SYMBOL :
         run instanceof ProgressRun ? PROGRESS :
         run instanceof IconRun || run instanceof TrendRun ? SHAPES : OTHER;
   }

   // the kind may have changed since; a run that is gone keeps its last kind
   @Override
   List<TitleProperty> getProperties() {
      RichTitle title = host.getRichTitle();
      TitleRun run = title == null ? null : title.getRun(id);
      return run == null ? properties : propertiesOf(run);
   }

   @Override
   boolean isIn(RichTitle title) {
      return title.getRun(id) != null;
   }

   @Override
   Object read(RichTitle title, TitleProperty prop) {
      TitleRun run = title.getRun(id);

      switch(prop) {
      case VALUE:
         return runtimeValue(run instanceof ProgressRun bar ? bar.getValue() :
                                ((TextRun) run).getValue());
      case TARGET:
         return runtimeValue(((ProgressRun) run).getTarget());
      case DRIVER:
         return runtimeValue(run.getDriver());
      case VISIBLE:
         return !run.isScriptHidden();
      case COLOR:
         return RichTitleValues.colorText(run.getForeground(), host);
      case TRACK:
         return RichTitleValues.colorText(((ProgressRun) run).getTrack(), host);
      case FONT:
         return run.getFont();
      case FORMAT:
         return RichTitleValues.formatParts(((TextRun) run).getFormat());
      case NULL_TEXT:
         return run instanceof ProgressRun bar ? bar.getNullText() :
            ((TextRun) run).getNullText();
      case SHAPE:
         return ((SymbolRun) run).getShape().getName();
      case TOOLTIP:
         return ((SymbolRun) run).getTooltipText();
      case POLARITY:
         Polarity polarity = ((BadgeRun) run).getPolarity();
         return polarity == null ? null : polarity.getName();
      case SHOW_STATE_WORD:
         return ((BadgeRun) run).isShowStateWord();
      default:
         return null;
      }
   }

   private static Object runtimeValue(DynamicValue value) {
      return value == null ? null : value.getRuntimeValue(true);
   }

   @Override
   boolean write(RichTitle title, TitleProperty prop, Object value) {
      return title.overrideRun(id, prop, value);
   }

   // as in the dialog, only a text or a symbol follows a series
   @Override
   boolean isSeriesAllowed(TitleProperty prop) {
      List<TitleProperty> props = getProperties();
      return prop == COLOR && (props == TEXT || props == SYMBOL);
   }

   @Override
   String describe() {
      return "titleRun(" + RichTitleValues.describe(name) + ")";
   }

   private static final List<TitleProperty> TEXT =
      List.of(VALUE, DRIVER, VISIBLE, COLOR, FONT, FORMAT, NULL_TEXT);
   private static final List<TitleProperty> BADGE = List.of(
      VALUE, DRIVER, VISIBLE, COLOR, FONT, FORMAT, NULL_TEXT, POLARITY, SHOW_STATE_WORD);
   private static final List<TitleProperty> SYMBOL =
      List.of(DRIVER, VISIBLE, COLOR, FONT, SHAPE, TOOLTIP);
   // no font: a bar draws no text
   private static final List<TitleProperty> PROGRESS =
      List.of(VALUE, TARGET, DRIVER, VISIBLE, COLOR, TRACK, NULL_TEXT);
   // an icon or a trend: no text, so no font
   private static final List<TitleProperty> SHAPES = List.of(DRIVER, VISIBLE, COLOR);
   private static final List<TitleProperty> OTHER = List.of(VISIBLE, COLOR, FONT);
   private final String id;
   private final String name;
   private final List<TitleProperty> properties;
}
