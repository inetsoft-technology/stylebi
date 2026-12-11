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
package inetsoft.util.graphics;

import org.junit.jupiter.api.Test;
import org.w3c.dom.*;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The data attributes of an annotation group hold user values (a Gantt bar's task id, an
 * arrow's predecessor and successor ids). Written with markup characters, the svg stays
 * well-formed and the values read back as they were given.
 */
class BatikSVGSupportAnnotationTest {
   @Test
   void attributeValuesWithMarkupCharactersRoundTrip() throws Exception {
      Map<String, String> attrs = new LinkedHashMap<>();
      attrs.put(SVGSupport.ATTR_TASK, "R&D \"1\" <b>");
      attrs.put(SVGSupport.ATTR_SOURCE, "A&\"<1");
      attrs.put(SVGSupport.ATTR_TARGET, "B<&\"'>2");

      BatikSVGSupport support = new BatikSVGSupport();
      Graphics2D g = support.createSVGGraphics();
      support.beginAnnotationGroup(g, SVGSupport.ANNOTATION_LINK, attrs);
      g.setColor(Color.BLACK);
      g.drawLine(0, 0, 10, 10);
      support.endAnnotationGroup(g);

      ByteArrayOutputStream out = new ByteArrayOutputStream();
      support.writeSVG(g, out);

      // parsing fails on an svg that is not well-formed
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      Document doc = factory.newDocumentBuilder()
         .parse(new ByteArrayInputStream(out.toByteArray()));
      NodeList groups = doc.getElementsByTagNameNS("*", "g");
      Element group = null;

      for(int i = 0; i < groups.getLength(); i++) {
         Element el = (Element) groups.item(i);

         if(SVGSupport.ANNOTATION_LINK.equals(el.getAttribute("class"))) {
            group = el;
         }
      }

      assertNotNull(group, out.toString());

      for(Map.Entry<String, String> attr : attrs.entrySet()) {
         assertEquals(attr.getValue(), group.getAttribute("data-" + attr.getKey()),
                      attr.getKey());
      }
   }
}
