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
package inetsoft.uql.asset.sync;

import inetsoft.report.CellBinding;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The places in a viewsheet document, or in the state of a bookmark, that hold a script, and so
 * may call <code>runQuery</code>. The dependency index and the renames must agree on them.
 */
public final class ViewsheetScripts {
   private ViewsheetScripts() {
   }

   /**
    * A script in the text of an element, or in one of its attributes.
    */
   record Script(Element element, String attribute) {
      String getText() {
         return attribute == null ? Tool.getValue(element) : element.getAttribute(attribute);
      }

      void setText(String text) {
         if(attribute == null) {
            DependencyTransformer.replaceElementCDATANode(element, text);
         }
         else {
            element.setAttribute(attribute, text);
         }
      }

      /**
       * Check if this is the script of onInit, onLoad or an assembly.
       */
      boolean isComponentScript() {
         return attribute == null && COMPONENT_SCRIPTS.contains(element.getTagName());
      }
   }

   /**
    * Get the scripts of an element and of all its descendants.
    */
   static List<Script> getScripts(Element root) {
      List<Script> scripts = new ArrayList<>();
      addScripts(root, scripts);
      NodeList elements = root.getElementsByTagName("*");

      for(int i = 0; i < elements.getLength(); i++) {
         addScripts((Element) elements.item(i), scripts);
      }

      return scripts;
   }

   private static void addScripts(Element elem, List<Script> scripts) {
      String text = Tool.getValue(elem);

      if(text != null && (isScriptElement(elem) || isDynamicValue(text))) {
         scripts.add(new Script(elem, null));
      }

      NamedNodeMap attributes = elem.getAttributes();

      for(int i = 0; i < attributes.getLength(); i++) {
         Node attribute = attributes.item(i);

         if(isDynamicValue(attribute.getNodeValue())) {
            scripts.add(new Script(elem, attribute.getNodeName()));
         }
      }
   }

   private static boolean isScriptElement(Element elem) {
      String tag = elem.getTagName();
      return COMPONENT_SCRIPTS.contains(tag) || "onClick".equals(tag) ||
         // a calculated field
         elem.getAttribute("class").endsWith(".ExpressionRef") ||
         // a formula cell, or the aggregate expression of a cell, of a freehand table
         "value".equals(tag) && isChildOf(elem, "cellBinding") &&
         String.valueOf(CellBinding.BIND_FORMULA)
            .equals(((Element) elem.getParentNode()).getAttribute("type")) ||
         "expression".equals(tag) && isChildOf(elem, "cellBinding") ||
         // a condition or highlight value, which may also be SQL
         "expression".equals(tag) && isChildOf(elem, "expressionValue") &&
         ExpressionValue.JAVASCRIPT.equals(
            Tool.getChildValueByTagName((Element) elem.getParentNode(), "type")) ||
         // the expression of a variable or parameter value
         "valuenode".equals(tag) && "true".equals(elem.getAttribute("isExpression"));
   }

   private static boolean isChildOf(Element elem, String tag) {
      return elem.getParentNode() instanceof Element parent && tag.equals(parent.getTagName());
   }

   private static boolean isDynamicValue(String value) {
      return value.startsWith("=");
   }

   /**
    * Get the worksheets that the scripts of a viewsheet read with <code>runQuery</code>. The
    * scripts of an embedded viewsheet are left to its own document.
    *
    * @param orgId the organization of the viewsheet.
    */
   public static Set<AssetEntry> getQueryWorksheets(Viewsheet vs, String orgId) {
      Set<AssetEntry> worksheets = new LinkedHashSet<>();
      Element root;

      try {
         StringWriter xml = new StringWriter();

         try(PrintWriter writer = new PrintWriter(xml)) {
            vs.writeXML(writer);
         }

         root = Tool.parseXML(
            new ByteArrayInputStream(xml.toString().getBytes(StandardCharsets.UTF_8)),
            "UTF-8", false, false).getDocumentElement();
      }
      catch(Exception e) {
         LOG.warn("Failed to read the scripts of {}, its queries are not recorded", vs, e);
         return worksheets;
      }

      List<String> scripts = getScripts(root).stream()
         .filter(script -> {
            Element level = AssetDependencyTransformer.getSheetLevel(script.element());
            return level == null || level == root;
         })
         .map(Script::getText)
         .toList();

      // the name may be held in a variable that another script passes to runQuery
      if(scripts.stream().noneMatch(script -> script.contains("runQuery"))) {
         return worksheets;
      }

      for(String script : scripts) {
         for(String literal : ScriptTableRenamer.getLiterals(script)) {
            AssetEntry entry = getWorksheet(literal, orgId);

            if(entry != null) {
               worksheets.add(entry);
            }
         }
      }

      return worksheets;
   }

   /**
    * Get the global or private worksheet named by the argument of a <code>runQuery</code> call,
    * or null.
    */
   static AssetEntry getWorksheet(String query, String orgId) {
      if(!query.startsWith("ws:")) {
         return null;
      }

      try {
         AssetEntry entry = AssetEntry.createAssetEntry(query, orgId);
         return entry != null && entry.isWorksheet() &&
            (entry.getScope() == AssetRepository.GLOBAL_SCOPE ||
             entry.getScope() == AssetRepository.USER_SCOPE) ? entry : null;
      }
      catch(Exception ignore) {
         // not a worksheet
         return null;
      }
   }

   private static final Set<String> COMPONENT_SCRIPTS =
      Set.of("initScript", "loadScript", "script");
   private static final Logger LOG = LoggerFactory.getLogger(ViewsheetScripts.class);
}
