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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.report.StyleFont;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.awt.Font;
import java.util.*;

/**
 * Builds the pieces of a KPI card from its settings, and changes them one by one.
 */
public final class KpiCardLayouts {
   private KpiCardLayouts() {
   }

   /**
    * Builds the untouched card of the settings.
    */
   public static RichTitle build(KpiCard card) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(
         TitleColumn.Width.FILL, card.getLayout() == KpiCard.Layout.CENTRED ?
         TitleColumn.Align.CENTER : TitleColumn.Align.START));

      for(String id : pieces(card)) {
         addRow(title, run(card, id));
      }

      return title;
   }

   /**
    * Applies a change of the settings to the pieces it concerns, and to nothing else of the
    * title. A changed layout is ignored: that needs {@link #build}.
    */
   public static void update(RichTitle title, KpiCard before, KpiCard after) {
      Set<String> old = pieces(before);
      Set<String> asked = pieces(after);

      for(String id : old) {
         if(!asked.contains(id)) {
            removePiece(title, id);
         }
      }

      for(String id : asked) {
         if(!old.contains(id)) {
            addPiece(title, after, id);
         }
      }

      if(!Objects.equals(before.getLabel(), after.getLabel()) && after.getLabel() != null &&
         title.getRun(KpiCardNames.LABEL_RUN) instanceof TextRun label)
      {
         label.setValue(after.getLabel());
      }
   }

   /**
    * @return true if the title is not the one {@link #build} makes.
    */
   public static boolean isEdited(RichTitle title, KpiCard card) {
      return !build(card).equals(title);
   }

   /**
    * @return the IDs of the pieces the settings ask for, in the order they are built.
    */
   public static Set<String> pieces(KpiCard card) {
      Set<String> ids = new LinkedHashSet<>();

      if(card.getLabel() != null) {
         ids.add(KpiCardNames.LABEL_RUN);
      }

      ids.add(KpiCardNames.VALUE_RUN);
      return ids;
   }

   public static boolean hasPiece(RichTitle title, String id) {
      return title.getRun(id) != null;
   }

   /**
    * Adds a piece the title doesn't have; does nothing when it has it or can't have it.
    */
   public static void addPiece(RichTitle title, KpiCard card, String id) {
      TitleRun run = hasPiece(title, id) ? null : run(card, id);

      if(run != null) {
         addRow(title, run);
      }
   }

   /**
    * Removes a piece and leaves its cell.
    */
   public static void removePiece(RichTitle title, String id) {
      for(TitleCell cell : title.getCells()) {
         cell.getRuns().removeIf(run -> id.equals(run.getId()));
      }
   }

   /**
    * Takes the texts an author changed in the pieces into the settings.
    */
   public static void readBack(KpiCard card, RichTitle title) {
      if(title.getRun(KpiCardNames.LABEL_RUN) instanceof TextRun label) {
         card.setLabel(label.getValue().getDValue());
      }
   }

   private static void addRow(RichTitle title, TitleRun run) {
      TitleCell cell = new TitleCell(title.getRows().size(), 0);
      cell.getRuns().add(run);
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(cell);
   }

   // null for a piece that can't be made
   private static TitleRun run(KpiCard card, String id) {
      return switch(id) {
         case KpiCardNames.LABEL_RUN -> label(card);
         case KpiCardNames.VALUE_RUN -> value();
         default -> null;
      };
   }

   private static TextRun label(KpiCard card) {
      TextRun run = new TextRun(KpiCardNames.LABEL_RUN,
                                card.getLabel() == null ? "" : card.getLabel());
      run.setFont(font(Font.PLAIN, TEXT_SIZE));
      run.setForeground(RunColor.tone(Tone.MUTED));
      return run;
   }

   private static TextRun value() {
      TextRun run = new TextRun(KpiCardNames.VALUE_RUN,
                                KpiCardNames.cardValue(KpiCardNames.VALUE));
      run.setFont(font(Font.BOLD, VALUE_SIZE));
      run.setValueRun(true);
      return run;
   }

   // the default family stands for the object's
   private static Font font(int style, int size) {
      return new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, style, size);
   }

   private static final int TEXT_SIZE = 12;
   private static final int VALUE_SIZE = 24;
}
