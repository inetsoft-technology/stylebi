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
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * Loads the gallery patterns of the rich title fixture.
 */
public final class RichTitleFixtures {
   private RichTitleFixtures() {
   }

   /**
    * @return the rich title of the named pattern in gallery-s1.xml.
    */
   public static RichTitle pattern(String name) throws Exception {
      return pattern("gallery-s1.xml", name);
   }

   /**
    * @return the rich title of the named pattern in a gallery file beside this class.
    */
   public static RichTitle pattern(String file, String name) throws Exception {
      try(InputStream in = RichTitleFixtures.class.getResourceAsStream(file)) {
         Document doc = Tool.parseXML(new InputStreamReader(in, "UTF-8"));
         NodeList patterns = doc.getDocumentElement().getElementsByTagName("pattern");

         for(int i = 0; i < patterns.getLength(); i++) {
            Element pattern = (Element) patterns.item(i);

            if(name.equals(pattern.getAttribute("name"))) {
               RichTitle title = new RichTitle();
               title.parseXML(Tool.getChildNodeByTagName(pattern, "richTitle"));
               return title;
            }
         }
      }

      throw new IllegalArgumentException(name);
   }

   /**
    * @return a title of one cell holding one text run in a tone.
    */
   public static RichTitle oneToneRun(Tone tone) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", "Revenue");
      run.setForeground(RunColor.tone(tone));
      cell.getRuns().add(run);
      title.getCells().add(cell);
      return title;
   }
}
