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
package inetsoft.uql.viewsheet.internal;

import org.w3c.dom.*;

import java.util.*;

/**
 * A three way merge of the XML of one Follow dashboard, used to write the canonical light file of
 * a copy that was stamped for a dark shell. The inputs are the stored light state, the same sheet
 * as stamped dark (the base of every change made since), the sheet as it is now, and the current
 * sheet re-seeded light (the answer for a place the author's own change reached).
 *
 * <p>A place the current sheet still holds as the dark stamp wrote it takes the stored light
 * value. A seed cannot do that: it does not undo every default it wrote, such as a format's
 * defined flags. A place that changed since the stamp takes the re-seeded value, which keeps the
 * author's change and has the light defaults around it. The merge is on the serialized form and
 * knows nothing about the seeds.
 */
final class FollowMerge {
   private FollowMerge() {
   }

   /**
    * The names of the assemblies directly in a sheet's XML.
    */
   static Set<String> assemblyNames(Element sheet) {
      Set<String> names = new HashSet<>();

      for(Element list : children(sheet)) {
         if("assemblies".equals(list.getTagName())) {
            for(Element one : children(list)) {
               names.add(identity(one));
            }
         }
      }

      return names;
   }

   /**
    * The merged element, owned by the document of {@code reseeded}.
    */
   static Element merge(Element light, Element dark, Element current, Element reseeded) {
      return merge(light, dark, current, reseeded, reseeded.getOwnerDocument());
   }

   private static Element merge(Element l, Element d, Element c, Element f, Document doc) {
      if(same(c, d)) {
         return (Element) doc.importNode(l, true);
      }

      if(!f.getTagName().equals(l.getTagName()) || !f.getTagName().equals(c.getTagName()) ||
         !f.getTagName().equals(d.getTagName()))
      {
         return (Element) doc.importNode(f, true);
      }

      Element out = doc.createElement(f.getTagName());
      mergeAttributes(l, d, c, f, out);

      List<Element> fc = children(f);

      if(fc.isEmpty() && children(c).isEmpty() && children(d).isEmpty() && children(l).isEmpty()) {
         // a leaf: its text
         copyText(same(textOf(c), textOf(d)) ? l : f, out, doc);
         return out;
      }

      Map<String, Element> lm = keyed(children(l));
      Map<String, Element> dm = keyed(children(d));
      Map<String, Element> cm = keyed(children(c));
      Map<String, Element> fm = keyed(fc);
      LinkedHashSet<String> order = new LinkedHashSet<>(fm.keySet());
      order.addAll(lm.keySet());

      for(String key : order) {
         Element fe = fm.get(key);
         Element le = lm.get(key);
         Element de = dm.get(key);
         Element ce = cm.get(key);
         boolean unchanged = de != null && ce != null && same(ce, de);

         if(fe != null) {
            if(le != null && de != null && ce != null) {
               out.appendChild(merge(le, de, ce, fe, doc));
            }
            else if(le == null && unchanged) {
               // the light state has no such element
               continue;
            }
            else {
               out.appendChild(doc.importNode(fe, true));
            }
         }
         else if(le != null && unchanged) {
            out.appendChild(doc.importNode(le, true));
         }
      }

      return out;
   }

   private static void mergeAttributes(Element l, Element d, Element c, Element f, Element out) {
      Set<String> names = new TreeSet<>();
      for(Element e : List.of(l, d, c, f)) {
         NamedNodeMap map = e.getAttributes();

         for(int i = 0; i < map.getLength(); i++) {
            names.add(map.item(i).getNodeName());
         }
      }

      // keep the attribute order of the re-seeded copy, which is the writer's order
      List<String> ordered = new ArrayList<>();
      NamedNodeMap fa = f.getAttributes();

      for(int i = 0; i < fa.getLength(); i++) {
         ordered.add(fa.item(i).getNodeName());
      }

      for(String name : names) {
         if(!ordered.contains(name)) {
            ordered.add(name);
         }
      }

      for(String name : ordered) {
         String cv = c.hasAttribute(name) ? c.getAttribute(name) : null;
         String dv = d.hasAttribute(name) ? d.getAttribute(name) : null;
         Element from = Objects.equals(cv, dv) ? l : f;

         if(from.hasAttribute(name)) {
            out.setAttribute(name, from.getAttribute(name));
         }
      }
   }

   private static void copyText(Element from, Element to, Document doc) {
      for(Node n = from.getFirstChild(); n != null; n = n.getNextSibling()) {
         if(n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
            to.appendChild(doc.importNode(n, true));
         }
      }
   }

   private static String textOf(Element e) {
      StringBuilder buf = new StringBuilder();

      for(Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
         if(n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
            buf.append(n.getNodeValue());
         }
      }

      return buf.toString().trim();
   }

   private static boolean same(String a, String b) {
      return a.equals(b);
   }

   private static List<Element> children(Element e) {
      List<Element> list = new ArrayList<>();

      for(Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
         if(n instanceof Element child) {
            list.add(child);
         }
      }

      return list;
   }

   /**
    * The children by identity: an assembly by its name, a format by its data path, anything else
    * by its tag and its place among the children of that tag.
    */
   private static Map<String, Element> keyed(List<Element> list) {
      Map<String, Element> map = new LinkedHashMap<>();
      Map<String, Integer> seen = new HashMap<>();

      for(Element e : list) {
         String id = identity(e);
         String tag = e.getTagName();
         int n = seen.merge(tag + "|" + id, 1, Integer::sum) - 1;
         map.put(tag + "|" + id + "|" + n, e);
      }

      return map;
   }

   private static String identity(Element e) {
      if("oneAssembly".equals(e.getTagName())) {
         for(Element child : children(e)) {
            for(Element info : children(child)) {
               if("assemblyInfo".equals(info.getTagName())) {
                  for(Element name : children(info)) {
                     if("name".equals(name.getTagName())) {
                        return textOf(name);
                     }
                  }
               }
            }
         }
      }

      for(Element child : children(e)) {
         if("tableDataPath".equals(child.getTagName())) {
            return flat(child);
         }
      }

      return "";
   }

   private static String flat(Element e) {
      StringBuilder buf = new StringBuilder();
      flat(e, buf);
      return buf.toString();
   }

   private static void flat(Element e, StringBuilder buf) {
      buf.append('<').append(e.getTagName());
      NamedNodeMap map = e.getAttributes();
      TreeMap<String, String> attrs = new TreeMap<>();

      for(int i = 0; i < map.getLength(); i++) {
         attrs.put(map.item(i).getNodeName(), map.item(i).getNodeValue());
      }

      attrs.forEach((k, v) -> buf.append(' ').append(k).append('=').append(v));
      buf.append('>').append(textOf(e));

      for(Element child : children(e)) {
         flat(child, buf);
      }
   }

   private static boolean same(Element a, Element b) {
      return flat(a).equals(flat(b));
   }
}
