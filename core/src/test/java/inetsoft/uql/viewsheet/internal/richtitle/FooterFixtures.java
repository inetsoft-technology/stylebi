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

import inetsoft.util.Tool;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;

/**
 * Chart footers for tests.
 */
public final class FooterFixtures {
   private FooterFixtures() {
   }

   /**
    * @return an empty footer of a start column and an end column.
    */
   public static RichTitle empty(int rows) {
      RichTitle footer = new RichTitle();
      footer.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      footer.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.END));

      for(int i = 0; i < rows; i++) {
         footer.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         footer.getCells().add(new TitleCell(i, 0));
         footer.getCells().add(new TitleCell(i, 1));
      }

      return footer;
   }

   /**
    * @return a one-row footer with a start cell of a text run per value: r1, r2, ...
    */
   public static RichTitle texts(String... values) {
      RichTitle footer = empty(1);

      for(int i = 0; i < values.length; i++) {
         add(footer, 0, 0, new TextRun("r" + (i + 1), values[i]));
      }

      return footer;
   }

   /**
    * @return a one-row footer that ends in the last-updated time, r2.
    */
   public static RichTitle updated() {
      RichTitle footer = texts("Source: Billing");
      TextRun literal = new TextRun("r3", "Updated ");
      add(footer, 0, 1, literal);
      add(footer, 0, 1, time("r2"));
      return footer;
   }

   /**
    * @return two rows: text at both ends, then a dot with text and the last-updated time.
    */
   public static RichTitle twoRows() {
      RichTitle footer = empty(2);
      add(footer, 0, 0, new TextRun("r1", "1-2h is the largest bucket"));
      add(footer, 0, 1, new TextRun("r2", "Source: sessions"));
      add(footer, 1, 0, new SymbolRun("r3", SymbolShape.DOT));
      add(footer, 1, 0, new TextRun("r4", "Forecast if nothing changes."));
      add(footer, 1, 1, time("r5"));
      return footer;
   }

   public static TextRun time(String id) {
      TextRun run = new TextRun(id, "");
      run.setSource(TextRun.LAST_UPDATED);
      return run;
   }

   public static void add(RichTitle footer, int row, int col, TitleRun run) {
      footer.getCell(row, col).getRuns().add(run);
   }

   public static String write(RichTitle footer) {
      StringWriter text = new StringWriter();
      PrintWriter writer = new PrintWriter(text);
      footer.writeXML(writer, TitleFooter.TAG);
      writer.flush();
      return text.toString().replace("\r\n", "\n");
   }

   public static RichTitle parse(String xml) throws Exception {
      RichTitle footer = new RichTitle();
      footer.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return footer;
   }

   /**
    * @return the drawn text, a line per row, the runs of a row joined with "|".
    */
   public static String drawn(ResolvedRichTitle footer) {
      StringBuilder text = new StringBuilder();
      int row = -1;

      for(ResolvedCell cell : footer.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            text.append(row < 0 ? "" : row == cell.getRow() ? "|" : "\n");
            row = cell.getRow();
            line.getRuns().forEach(run -> text.append(run.getText() == null ? "" : run.getText()));
         }
      }

      return text.toString();
   }
}
