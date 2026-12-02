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
package inetsoft.uql.jdbc;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.*;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82978, the Derby hour_part mapped a NULL date to hour 0, so a pushed-down group by
 * HourOfDay merged the NULL rows into hour 0. NULL must stay NULL, as on the other databases.
 */
@Tag("core")
class DerbyHourPartNullTest {
   @Test
   void derbyHourPartKeepsNull() throws Exception {
      String command = null;

      try(InputStream in = getClass().getResourceAsStream("/inetsoft/uql/sqlhelper.xml")) {
         assertNotNull(in);
         NodeList list = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(in).getElementsByTagName("sqlfunc");

         for(int i = 0; i < list.getLength(); i++) {
            Element e = (Element) list.item(i);

            if("derby".equals(e.getAttribute("type")) &&
               "hour_part".equals(e.getAttribute("function")))
            {
               command = e.getAttribute("command");
            }
         }
      }

      assertNotNull(command);
      assertEquals("hour({0})", command);
   }
}
