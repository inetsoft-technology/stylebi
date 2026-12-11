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
package inetsoft.util.graphics.animation;

import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.Test;
import org.w3c.dom.*;

import javax.xml.parsers.DocumentBuilderFactory;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Gantt link arrows ({@code inetsoft-link} groups) in the injected hover CSS and entrance
 * animation: a bar hover dims the arrows it does not activate, an arrow hover dims everything
 * else, the arrows fade in after the bars, and a chart without arrows gets none of it.
 */
class SVGAnimationDOMInjectorGanttLinkTest {
   private static final String HINT = SVGSupport.ANIMATION_GROW + ":" +
      SVGSupport.ANIMATION_FLAG_GANTT + ":" + SVGSupport.ANIMATION_FLAG_LINKS;

   @Test
   void aBarHoverDimsTheArrowsItDoesNotActivate() throws Exception {
      Document doc = ganttWithLinks();
      SVGAnimationDOMInjector.injectAnimation(doc.getDocumentElement(), HINT);
      String css = css(doc);

      assertTrue(css.contains("svg:has(.inetsoft-bar.inetsoft-active) " +
                              ".inetsoft-link:not(.inetsoft-active)"), css);
      // a milestone hover too (gated on .ready like every point rule)
      assertTrue(css.contains("svg.ready:has(.inetsoft-point.inetsoft-active) " +
                              ".inetsoft-link:not(.inetsoft-active)"), css);
      // another tile of a split chart
      assertTrue(css.contains("svg.inetsoft-dim-all .inetsoft-link"), css);
      assertTrue(css.contains(".inetsoft-link{transition:" + AnimationConstants.HOVER_TRANSITION),
                 css);
   }

   @Test
   void anArrowHoverDimsEverythingElse() throws Exception {
      Document doc = ganttWithLinks();
      SVGAnimationDOMInjector.injectAnimation(doc.getDocumentElement(), HINT);
      String css = css(doc);

      for(String other : new String[] { ".inetsoft-link", ".inetsoft-bar", ".inetsoft-bar-label" })
      {
         assertTrue(css.contains("svg:has(.inetsoft-link.inetsoft-active) " + other +
                                 ":not(.inetsoft-active)"), other + ": " + css);
      }

      for(String other : new String[] { ".inetsoft-point", ".inetsoft-point-label" }) {
         assertTrue(css.contains("svg.ready:has(.inetsoft-link.inetsoft-active) " + other +
                                 ":not(.inetsoft-active)"), other + ": " + css);
      }
   }

   @Test
   void aChartWithoutArrowsGetsTheSameCssAsBefore() throws Exception {
      Document with = ganttWithLinks();
      Document without = ganttWithLinks();
      Element svg = without.getDocumentElement();

      for(Element link : groups(svg, SVGSupport.ANNOTATION_LINK)) {
         svg.removeChild(link);
      }

      // the hover css alone (no animation)
      String noanim = ":" + SVGSupport.ANIMATION_FLAG_NOANIM;
      SVGAnimationDOMInjector.injectAnimation(with.getDocumentElement(), HINT + noanim);
      SVGAnimationDOMInjector.injectAnimation(
         svg, SVGSupport.ANIMATION_GROW + ":" + SVGSupport.ANIMATION_FLAG_GANTT + noanim);
      String withCss = css(with);
      String withoutCss = css(without);

      assertFalse(withoutCss.contains("inetsoft-link"), withoutCss);
      assertTrue(withoutCss.contains(barRule()), "premise: the bar rule " + withoutCss);
      // the existing rules are untouched: the arrows' rules are only added after them
      assertTrue(withCss.startsWith(withoutCss), withCss);
      assertTrue(withCss.length() > withoutCss.length());
   }

   @Test
   void theArrowsFadeInAfterTheBars() throws Exception {
      Document doc = ganttWithLinks();
      SVGAnimationDOMInjector.injectAnimation(doc.getDocumentElement(), HINT);
      double lastBar = 0;

      for(Element bar : groups(doc.getDocumentElement(), SVGSupport.ANNOTATION_BAR)) {
         lastBar = Math.max(lastBar, delay(firstChildStyle(bar)));
      }

      for(Element link : groups(doc.getDocumentElement(), SVGSupport.ANNOTATION_LINK)) {
         String style = firstChildStyle(link);

         assertTrue(style.contains("inetsoft-bar-fade"), style);
         assertTrue(delay(style) >= lastBar + AnimationConstants.DURATION - 0.01,
                    "the arrow starts after the last bar: " + style + ", last bar " + lastBar);
         // the group's own opacity stays free for the hover dim
         assertFalse(link.getAttribute("style").contains("animation"), link.getAttribute("style"));
      }
   }

   @Test
   void withoutTheFlagTheArrowsAreNotAnimated() throws Exception {
      Document doc = ganttWithLinks();
      SVGAnimationDOMInjector.injectAnimation(
         doc.getDocumentElement(), SVGSupport.ANIMATION_GROW + ":" + SVGSupport.ANIMATION_FLAG_GANTT);

      for(Element link : groups(doc.getDocumentElement(), SVGSupport.ANNOTATION_LINK)) {
         assertEquals("", firstChildStyle(link));
      }

      // design time: the hover css, no animation
      Document noanim = ganttWithLinks();
      SVGAnimationDOMInjector.injectAnimation(noanim.getDocumentElement(),
                                              HINT + ":" + SVGSupport.ANIMATION_FLAG_NOANIM);

      assertTrue(css(noanim).contains("svg:has(.inetsoft-bar.inetsoft-active) " +
                                      ".inetsoft-link:not(.inetsoft-active)"));

      for(Element link : groups(noanim.getDocumentElement(), SVGSupport.ANNOTATION_LINK)) {
         assertEquals("", firstChildStyle(link));
      }
   }

   // ---- harness -----------------------------------------------------------------------------

   private static String barRule() {
      String dim = String.format(java.util.Locale.US, "%.2f",
                                 AnimationConstants.HOVER_DIM_OPACITY);
      return "svg:has(.inetsoft-bar.inetsoft-active) .inetsoft-bar:not(.inetsoft-active)," +
         "svg:has(.inetsoft-bar.inetsoft-active) .inetsoft-bar-label:not(.inetsoft-active)" +
         "{opacity:" + dim + "!important}";
   }

   // two horizontal bars, a milestone and the arrow between the bars
   private static Document ganttWithLinks() throws Exception {
      DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
      dbf.setNamespaceAware(true);
      Document doc = dbf.newDocumentBuilder().newDocument();
      Element svg = doc.createElementNS(SVGAnimationDOMInjector.SVG_NS, "svg");
      svg.setAttribute("viewBox", "0 0 800 600");
      doc.appendChild(svg);
      group(doc, SVGSupport.ANNOTATION_BAR,
            Map.of("row", "0", "col", "2", "orient", "h", "task", "T01"), 0, 0, 200, 50);
      group(doc, SVGSupport.ANNOTATION_BAR,
            Map.of("row", "1", "col", "2", "orient", "h", "task", "T02"), 210, 100, 200, 50);
      group(doc, SVGSupport.ANNOTATION_POINT,
            Map.of("row", "1", "col", "4", "size", "9", "task", "T02"), 400, 120, 10, 10);
      group(doc, SVGSupport.ANNOTATION_LINK,
            Map.of("row", "-1000256", "col", "0", "source", "T01", "target", "T02"),
            200, 25, 10, 100);
      return doc;
   }

   // an annotation group wrapping an inner <g> with a rect, as the VOs paint
   private static void group(Document doc, String cssClass, Map<String, String> attrs,
                             double x, double y, double w, double h)
   {
      Element g = doc.createElementNS(SVGAnimationDOMInjector.SVG_NS, "g");
      g.setAttribute("class", cssClass);
      attrs.forEach((k, v) -> g.setAttribute("data-" + k, v));
      Element inner = doc.createElementNS(SVGAnimationDOMInjector.SVG_NS, "g");
      Element rect = doc.createElementNS(SVGAnimationDOMInjector.SVG_NS, "rect");
      rect.setAttribute("x", String.valueOf(x));
      rect.setAttribute("y", String.valueOf(y));
      rect.setAttribute("width", String.valueOf(w));
      rect.setAttribute("height", String.valueOf(h));
      inner.appendChild(rect);
      g.appendChild(inner);
      doc.getDocumentElement().appendChild(g);
   }

   private static java.util.List<Element> groups(Element svg, String cssClass) {
      java.util.List<Element> list = new java.util.ArrayList<>();
      NodeList nodes = svg.getElementsByTagNameNS("*", "g");

      for(int i = 0; i < nodes.getLength(); i++) {
         Element g = (Element) nodes.item(i);

         if(cssClass.equals(g.getAttribute("class"))) {
            list.add(g);
         }
      }

      return list;
   }

   private static String css(Document doc) {
      StringBuilder sb = new StringBuilder();
      NodeList nodes = doc.getDocumentElement().getElementsByTagNameNS("*", "style");

      for(int i = 0; i < nodes.getLength(); i++) {
         sb.append(nodes.item(i).getTextContent());
      }

      return sb.toString();
   }

   private static String firstChildStyle(Element group) {
      for(Node child = group.getFirstChild(); child != null; child = child.getNextSibling()) {
         if(child instanceof Element e) {
            return e.getAttribute("style");
         }
      }

      return null;
   }

   // the delay of an animation shorthand, its second time value
   private static double delay(String style) {
      Matcher m = Pattern.compile("[\\s,](\\d+\\.?\\d*)s").matcher(style);
      double first = -1;

      while(m.find()) {
         double v = Double.parseDouble(m.group(1));

         if(first >= 0) {
            return v;
         }

         first = v;
      }

      return 0;
   }
}
