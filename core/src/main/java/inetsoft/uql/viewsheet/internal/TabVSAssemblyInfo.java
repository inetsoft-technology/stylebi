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
package inetsoft.uql.viewsheet.internal;

import inetsoft.graph.GraphConstants;
import inetsoft.report.StyleConstants;
import inetsoft.report.TableDataPath;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.Tool;
import inetsoft.util.css.CSSConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.awt.*;
import java.awt.geom.Point2D;
import java.io.PrintWriter;
import java.util.function.Function;

/**
 * TabVSAssemblyInfo stores basic tab assembly information.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class TabVSAssemblyInfo extends ContainerVSAssemblyInfo {
   /**
    * Constructor.
    */
   public TabVSAssemblyInfo() {
      super();

      labelsValue.setDValue(new String[0]);
      bottomTabs.setDValue("false");
      setPixelSize(new Dimension(3 * AssetUtil.defw, 24));
   }

   @Override
   protected void setDefaultFormat(boolean border, boolean setFormat, boolean fill) {
      super.setDefaultFormat(border, setFormat, fill);

      getFormat().getDefaultFormat().setBordersValue(
         new Insets(GraphConstants.NONE, GraphConstants.NONE,
                    GraphConstants.THIN_LINE, GraphConstants.NONE));

      VSCompositeFormat activeFormat = new VSCompositeFormat();
      activeFormat.getCSSFormat().setCSSType(getObjCSSType());
      activeFormat.getCSSFormat().addCSSAttribute("active", "true");
      activeFormat.getDefaultFormat().setBordersValue(
         new Insets(GraphConstants.NONE, GraphConstants.NONE,
                    GraphConstants.THICK_LINE, GraphConstants.NONE));
      getFormatInfo().setFormat(ACTIVE_TAB_PATH, activeFormat);

      // this type overrides setDefaultFormat without calling the base chrome hook (see
      // VSAssemblyInfo.bypassesBaseChrome()), so seed color/corner here instead
      seedChromeDefaults(VizContext.of(this));
   }

   /**
    * Seed the modern-gated object border color and round corner, plus the active-tab indicator
    * color. This type bypasses the base chrome hook so it seeds its own.
    *
    * The active tab's indicator deliberately uses VSObjectChromeDefaults.activeIndicatorColor
    * (the same modern selection teal as bd-selected-cell / the composer's selection border)
    * rather than the neutral objectBorderColor used for the inactive-tab border: it's the only
    * visual cue for which tab is currently showing, and would otherwise become indistinguishable
    * from an inactive tab's modernized border.
    */
   @Override
   protected void seedChromeDefaults(VizContext ctx) {
      super.seedChromeDefaults(ctx); // no-op: this type bypasses the base hook

      Color borderColor = ctx.modern
         ? VSObjectChromeDefaults.objectBorderColor(ctx) : DEFAULT_BORDER_COLOR;
      int roundCorner = ctx.modern ? VSObjectChromeDefaults.cardCornerRadius() : 4;
      VSCompositeFormat objFormat = getFormat();

      // matches the base hook's own null-guard (VSAssemblyInfo.seedChromeDefaults): a
      // restored/malformed asset may be missing its OBJECTPATH format.
      if(objFormat != null) {
         // a legacy restore keeps a stored classic colour (see VSAssemblyInfo.writesBorderColor)
         if(writesBorderColor(ctx, VSObjectChromeDefaults.holdsModernBorder(
            objFormat.getDefaultFormat().getBorderColorsValue())))
         {
            objFormat.getDefaultFormat().setBorderColorsValue(
               new BorderColors(borderColor, borderColor, borderColor, borderColor));
         }

         objFormat.getDefaultFormat().setRoundCornerValue(roundCorner);
      }

      VSCompositeFormat activeFormat = getFormatInfo().getFormat(ACTIVE_TAB_PATH);

      if(activeFormat != null) {
         Color activeColor = ctx.modern
            ? VSObjectChromeDefaults.activeIndicatorColor(ctx) : LEGACY_ACTIVE_TAB_COLOR;

         if(writesBorderColor(ctx, VSObjectChromeDefaults.holdsModernActiveIndicator(
            activeFormat.getDefaultFormat().getBorderColorsValue())))
         {
            activeFormat.getDefaultFormat().setBorderColorsValue(
               new BorderColors(activeColor, activeColor, activeColor, activeColor));
         }

         activeFormat.getDefaultFormat().setRoundCornerValue(roundCorner);
      }
   }

   // legacy active-tab indicator color, unchanged from before the modern seeding above
   private static final Color LEGACY_ACTIVE_TAB_COLOR = new Color(237, 113, 28);

   /**
    * Get the labels.
    */
   public String[] getLabels() {
      return labelsValue.getRValue();
   }

   /**
    * Set the labels.
    */
   public void setLabels(String[] labels) {
      labelsValue.setRValue(labels);
   }

   /**
    * Get the labels.
    */
   public String[] getLabelsValue() {
      return labelsValue.getDValue();
   }

   /**
    * Set the labels.
    */
   public void setLabelsValue(String[] labels) {
      labelsValue.setDValue(labels);
   }

   public void setBottomTabsValue(boolean bottomTabs) {
      this.bottomTabs.setDValue(String.valueOf(bottomTabs));
   }

   public boolean getBottomTabsValue() {
      return Boolean.parseBoolean(bottomTabs.getDValue());
   }

   /**
    * Get the selected object name.
    * @return the name of the selected object.
    */
   public String getSelected() {
      Object selected = selectedValue.getRValue();
      return selected == null ? null : selected + "";
   }

   /**
    * Set the selected object name.
    * @param selected the name of the selected object.
    */
   public void setSelected(String selected) {
      selectedValue.setRValue(selected);
   }

   /**
    * Get the selected object name.
    * @return the name of the selected object.
    */
   public String getSelectedValue() {
      return selectedValue.getDValue();
   }

   /**
    * Set the selected object name.
    * @param selected the name of the selected object.
    */
   public void setSelectedValue(String selected) {
      selectedValue.setDValue(selected);
   }

   /**
    * Clone this object.
    * @param shallow <tt>true</tt> to perform shallow clone,
    * <tt>false</tt> to perform deep clone.
    * @return the cloned object.
    */
   @Override
   public TabVSAssemblyInfo clone(boolean shallow) {
      try {
         TabVSAssemblyInfo info = (TabVSAssemblyInfo) super.clone(shallow);
         info.selectedValue = selectedValue == null ?
            null : (DynamicValue) selectedValue.clone();

         if(!shallow) {
            if(labelsValue != null) {
               info.labelsValue = labelsValue.clone();
            }
         }

         info.bottomTabs = bottomTabs == null ?
            null : (DynamicValue) bottomTabs.clone();

         return info;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone TabVSAssemblyInfo", ex);
      }

      return null;
   }

   @Override
   protected void writeAttributes(PrintWriter writer) {
      super.writeAttributes(writer);
      writer.print(" roundTopCornersOnly=\"" + roundTopCornersOnly + "\"");
      writer.print(" bottomTabs=\"" + bottomTabs.getDValue() + "\"");
      writer.print(" roundBottomCornersOnly=\"" + roundBottomCornersOnly + "\"");
   }

   @Override
   protected void parseAttributes(Element elem) {
      super.parseAttributes(elem);
      String str = Tool.getAttribute(elem, "roundTopCornersOnly");

      if(str != null) {
         roundTopCornersOnly = Boolean.parseBoolean(str);
      }

      str = Tool.getAttribute(elem, "bottomTabs");

      if(str != null) {
         bottomTabs.setDValue(str);
      }

      str = Tool.getAttribute(elem, "roundBottomCornersOnly");

      if(str != null) {
         roundBottomCornersOnly = Boolean.parseBoolean(str);
      }
   }

   /**
    * Write contents.
    * @param writer the specified writer.
    */
   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      String[] labels = labelsValue.getRValue();
      writer.print("<labels>");

      for(int i = 0; labels != null && i < labels.length; i++) {
         writer.print("<label>");

         if(labels[i] != null) {
            // @by stephenwebster, For Bug #643
            // Localize the runtime label values.
            writer.print("<![CDATA[" + Tool.cdataText(Tool.localize(labels[i])) + "]]>");
         }

         writer.println("</label>");
      }

      writer.println("</labels>");

      if(selectedValue.getRValue() != null) {
         writer.print("<selected>");
         writer.print("<![CDATA[" + selectedValue.getRValue() + "]]>");
         writer.println("</selected>");
      }

      labels = labelsValue.getDValue();

      writer.print("<labelsValue>");

      for(int i = 0; labels != null && i < labels.length; i++) {
         writer.print("<label>");

         if(labels[i] != null) {
            writer.print("<![CDATA[" + Tool.cdataText(labels[i]) + "]]>");
         }

         writer.println("</label>");
      }

      writer.println("</labelsValue>");

      if(selectedValue.getDValue() != null) {
         writer.print("<selectedValue>");
         writer.print("<![CDATA[" + selectedValue.getDValue() + "]]>");
         writer.println("</selectedValue>");
      }
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    * @param isSiteAdminImport flag to force into current organization if site admin.
    */
   @Override
   protected void parseContents(Element elem, boolean isSiteAdminImport) throws Exception {
      super.parseContents(elem, isSiteAdminImport);

      Element node = Tool.getChildNodeByTagName(elem, "labelsValue");
      // @by billh, fix customer bug bug1297896608177
      node = node != null ? node : Tool.getChildNodeByTagName(elem, "labels");

      if(node != null) {
         NodeList list = Tool.getChildNodesByTagName(node, "label");
         labelsValue.setDValue(new String[list.getLength()]);

         for(int i = 0; i < list.getLength(); i++) {
            labelsValue.getDValue()[i] = Tool.getValue(list.item(i));
         }
      }
      else {
         labelsValue.setDValue(new String[0]);
      }

      Element selectedNode = Tool.getChildNodeByTagName(elem, "selectedValue");
      selectedNode = selectedNode == null ?
         Tool.getChildNodeByTagName(elem, "selected") : selectedNode;

      if(selectedNode != null) {
         selectedValue.setDValue(Tool.getValue(selectedNode));
      }
   }

   /**
    * Copy the view part assembly info.
    * @param info the specified viewsheet assembly info.
    * @param deep whether it is simply copy the properties of the parent.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean copyViewInfo(VSAssemblyInfo info, boolean deep) {
      boolean result = super.copyViewInfo(info, deep);

      if(deep) {
         TabVSAssemblyInfo tinfo = (TabVSAssemblyInfo) info;

         if(!Tool.equals(labelsValue, tinfo.labelsValue) ||
            !Tool.equals(getLabels(), tinfo.getLabels()))
         {
            labelsValue = tinfo.labelsValue;
            result = true;
         }

         if(!Tool.equals(selectedValue, tinfo.selectedValue) ||
            !Tool.equals(getSelected(), tinfo.getSelected()))
         {
            selectedValue = tinfo.selectedValue;
            result = true;
         }

         if(!Tool.equals(bottomTabs, tinfo.bottomTabs)) {
            bottomTabs = tinfo.bottomTabs;
            result = true;
         }

         if(roundBottomCornersOnly != tinfo.roundBottomCornersOnly) {
            roundBottomCornersOnly = tinfo.roundBottomCornersOnly;
            result = true;
         }

         if(roundTopCornersOnly != tinfo.roundTopCornersOnly) {
            roundTopCornersOnly = tinfo.roundTopCornersOnly;
            result = true;
         }

         // Unconditional: transient runtime plumbing, not observable state that should
         // affect dirty-checking (unlike the fields above, doesn't set result=true).
         // Without this, setVSAssemblyInfo() -- which merges via copyInfo()/copyViewInfo()
         // onto the pre-existing live info rather than swapping the reference -- would
         // silently drop any pending positionNeedsSync flag (or its clearing) carried by
         // a cloned info passed through it, e.g. from TabPropertyDialogService.
         positionNeedsSync = tinfo.positionNeedsSync;
      }

      return result;
   }

   /**
    * Get the object css default type.
    */
   @Override
   public String getObjCSSType() {
      return CSSConstants.TAB;
   }

   /**
    * Repositions the tab bar and adjusts children to be flush when the bottomTabs
    * property is toggled. Callers must guard against redundant calls.
    *
    * Bottom-tabs: tab bar moves below the lowest child's bottom edge.
    * Top-tabs: tab bar moves above the highest child's top edge.
    */
   public static void repositionForBottomTabs(TabVSAssemblyInfo tabInfo,
                                              Viewsheet vs,
                                              boolean toBottomTabs)
   {
      String[] children = tabInfo.getAssemblies();

      if(children == null || children.length == 0 || vs == null) {
         return;
      }

      Dimension tabDim = tabInfo.getPixelSize();

      if(tabDim == null || tabDim.height == 0) {
         return;
      }

      Point tabPos = tabInfo.getPixelOffset();

      if(tabPos == null) {
         return;
      }

      int tabHeight = tabDim.height;
      // VSAssembly::getPixelSize applies the assembly's minimum-size floor
      // (e.g. TableVSAssembly's 20x60); info.getPixelSize() would not.
      ChildExtent extent = scanChildExtent(children, vs,
         VSAssembly::getPixelOffset, VSAssembly::getPixelSize);

      if(extent == null) {
         return;
      }

      int newTabY = toBottomTabs
         ? extent.maxBottom()
         : Math.max(0, extent.minTop() - tabHeight);

      tabInfo.setPixelOffset(new Point(tabPos.x, newTabY));

      // reposition children whose edges aren't flush with the tab bar
      for(String childName : children) {
         VSAssembly child = (VSAssembly) vs.getAssembly(childName);

         if(child == null) {
            continue;
         }

         VSAssemblyInfo childInfo = child.getVSAssemblyInfo();
         Point childPos = child.getPixelOffset();
         int childHeight = getBottomTabChildHeight(child.getVSAssemblyInfo(), child.getPixelSize(),
            densityOf(vs));

         if(childPos == null || childHeight == 0) {
            continue;
         }

         int newChildY = toBottomTabs
            ? newTabY - childHeight   // bottom edge flush with tab bar top
            : newTabY + tabHeight;    // top edge flush with tab bar bottom

         if(newChildY != childPos.y) {
            childInfo.setPixelOffset(new Point(childPos.x, newChildY));
         }
      }
   }

   /**
    * Scaled-space counterpart of {@link #repositionForBottomTabs}. Lets a
    * runtime script toggle take effect immediately in layout previews. The
    * tab bar re-anchors to the children's extent, and children are then
    * re-flushed against the tab bar's new position -- mirroring the
    * master-pixel-space loop below. No-op in master view (no scaledPosition).
    */
   public static void repositionForBottomTabsInScaledSpace(TabVSAssemblyInfo tabInfo,
                                                           Viewsheet vs,
                                                           boolean toBottomTabs)
   {
      String[] children = tabInfo.getAssemblies();

      if(children == null || children.length == 0 || vs == null) {
         return;
      }

      Point tabScaledPos = tabInfo.getLayoutPosition(true);

      // scaledPosition unset → both overloads return the same layoutPosition object;
      // reference compare detects that case without exposing scaledPosition publicly.
      if(tabScaledPos == null || tabScaledPos == tabInfo.getLayoutPosition(false)) {
         return;
      }

      Dimension tabSize = tabInfo.getLayoutSize(true);

      if(tabSize == null) {
         tabSize = tabInfo.getLayoutSize(false);
      }

      if(tabSize == null || tabSize.height == 0) {
         return;
      }

      int tabHeight = tabSize.height;
      ChildExtent extent = scanChildExtent(children, vs,
         c -> c.getVSAssemblyInfo().getLayoutPosition(true),
         c -> c.getVSAssemblyInfo().getLayoutSize(true));

      if(extent == null) {
         return;
      }

      int newTabY = toBottomTabs
         ? extent.maxBottom()
         : Math.max(0, extent.minTop() - tabHeight);

      if(newTabY != tabScaledPos.y) {
         tabInfo.setScaledPosition(new Point(tabScaledPos.x, newTabY));
      }

      // Re-flush each child against the (possibly just-moved) tab bar. With a single
      // child this is a no-op (the tab was anchored to that same child's extent), but
      // with multiple children of differing heights, a child that isn't the tallest/
      // shortest (the one defining the extent) would otherwise keep the scaled Y a
      // prior full applyScale() pass computed for the OLD bottomTabs value -- e.g. a
      // short Text child stays pinned near the old top-tabs position instead of
      // following the tab bar to the bottom, until the next full refresh recalculates
      // it (Bug #76038).
      for(String childName : children) {
         VSAssembly child = (VSAssembly) vs.getAssembly(childName);

         if(child == null) {
            continue;
         }

         VSAssemblyInfo childInfo = child.getVSAssemblyInfo();
         Point childScaledPos = childInfo.getLayoutPosition(true);
         Dimension childScaledSize = childInfo.getLayoutSize(true);

         if(childScaledPos == null || childScaledSize == null) {
            continue;
         }

         int childHeight = getBottomTabChildHeight(childInfo, childScaledSize, densityOf(vs));

         if(childHeight == 0) {
            continue;
         }

         int newChildY = toBottomTabs
            ? newTabY - childHeight   // bottom edge flush with tab bar top
            : newTabY + tabHeight;    // top edge flush with tab bar bottom

         if(newChildY != childScaledPos.y) {
            childInfo.setScaledPosition(new Point(childScaledPos.x, newChildY));
         }
      }
   }

   /**
    * The density of the dashboard that holds the assemblies: its own value, or the org's. An
    * embedded asset takes the outermost page's density, as {@link VizContext#of} does.
    */
   private static String densityOf(Viewsheet vs) {
      for(Viewsheet parent; vs != null && (parent = vs.getViewsheet()) != null; vs = parent) {
      }

      return VSDensityDefaults.mode(vs == null ? null : vs.getViewsheetInfo());
   }

   /**
    * Tab children's vertical extent in some coordinate space.
    */
   public record ChildExtent(int minTop, int maxBottom) {}

   /**
    * Scan tab children for the bounding-box top/bottom in the coordinate space
    * defined by the accessors. Returns null when no child contributes a valid
    * extent. Shared by master-pixel, layout, and scaled-space anchor logic.
    * Accessors take VSAssembly (not VSAssemblyInfo) so callers can pick
    * floored sizes (e.g. {@link VSAssembly#getPixelSize}) when needed.
    */
   public static ChildExtent scanChildExtent(String[] children, Viewsheet vs,
                                             Function<VSAssembly, Point> posGetter,
                                             Function<VSAssembly, Dimension> sizeGetter)
   {
      int maxBottom = Integer.MIN_VALUE;
      int minTop = Integer.MAX_VALUE;
      boolean hasValid = false;

      for(String childName : children) {
         VSAssembly child = (VSAssembly) vs.getAssembly(childName);

         if(child == null) {
            continue;
         }

         Point pos = posGetter.apply(child);
         Dimension size = sizeGetter.apply(child);

         if(pos == null || size == null) {
            continue;
         }

         int height = getBottomTabChildHeight(child.getVSAssemblyInfo(), size, densityOf(vs));

         if(height == 0) {
            continue;
         }

         maxBottom = Math.max(maxBottom, pos.y + height);
         minTop = Math.min(minTop, pos.y);
         hasValid = true;
      }

      return hasValid ? new ChildExtent(minTop, maxBottom) : null;
   }

   /**
    * Reposition a single child assembly so its visual bottom edge is flush
    * with the tab bar's top edge. The tab bar itself is not moved.
    *
    * <p>This is useful when a property change (label, show type, size, etc.)
    * alters a child's effective height and only that child needs to be
    * adjusted without recalculating the entire tab layout.</p>
    *
    * @param tabInfo  the tab info; caller must verify the tab is in
    *                 bottom-tab mode before calling
    * @param childInfo the child assembly's info to reposition
    * @param childSize the child assembly's pixel size
    */
   public static void repositionChildForBottomTabs(TabVSAssemblyInfo tabInfo,
                                                   VSAssemblyInfo childInfo,
                                                   Dimension childSize)
   {
      Point tabPos = tabInfo.getPixelOffset();
      int childHeight = getBottomTabChildHeight(childInfo, childSize);

      if(tabPos == null || childHeight <= 0) {
         return;
      }

      int newChildY = tabPos.y - childHeight;
      Point childPos = childInfo.getPixelOffset();

      if(childPos != null && newChildY != childPos.y) {
         int dy = newChildY - childPos.y;
         childInfo.setPixelOffset(new Point(childPos.x, newChildY));

         if(childInfo.getLayoutPosition() != null) {
            childInfo.getLayoutPosition().translate(0, dy);
         }
      }
   }

   /**
    * Get the effective height for positioning a child in bottom tabs.
    * Dropdown components only show the title bar, so use title height
    * instead of the collapsed pixel height.
    *
    * <p>Note: uses design-time show type ({@code getShowTypeValue()}).
    * Label visibility and position use runtime-aware accessors since
    * {@code repositionForBottomTabs} is also called from script contexts
    * ({@link inetsoft.report.script.viewsheet.TabVSAScriptable}).</p>
    */
   public static int getBottomTabChildHeight(VSAssemblyInfo info, Dimension objectSize) {
      return getBottomTabChildHeight(info, objectSize, null);
   }

   /**
    * Get the effective height for positioning a child in bottom tabs.
    *
    * @param density the density of the dashboard that holds the child ("compact", "comfortable"
    *                or "dense"), or null to read it from the child's own dashboard. A Date field
    *                calendar (Bug #85437) returns its closed field height, 26 / 30 / 20,
    *                instead of the title height whatever its Show as value is.
    */
   public static int getBottomTabChildHeight(VSAssemblyInfo info, Dimension objectSize,
                                             String density)
   {
      if(info instanceof CalendarVSAssemblyInfo calInfo) {
         if(calInfo.rendersAsDateField()) {
            return density == null ? VSDensityDefaults.dateFieldHeight(info) :
               VSDensityDefaults.dateFieldHeight(density);
         }

         if(calInfo.getShowTypeValue() == CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE) {
            return calInfo.getTitleHeight();
         }
      }
      else if(info instanceof SelectionBaseVSAssemblyInfo selInfo) {
         if(selInfo.getShowTypeValue() == SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE) {
            return selInfo.getDropdownTitleHeight();
         }
      }

      int height = objectSize != null ? objectSize.height : 0;

      // top/bottom labels render outside the declared pixel size
      if(info instanceof InputVSAssemblyInfo inputInfo) {
         LabelInfo labelInfo = inputInfo.getLabelInfo();

         if(labelInfo != null && labelInfo.isLabelVisible()) {
            String position = labelInfo.getLabelPosition();

            if(LabelInfo.TOP.equals(position) || LabelInfo.BOTTOM.equals(position)) {
               height += labelInfo.getRenderedHeight() + labelInfo.getLabelGap();
            }
         }
      }

      return height;
   }

   /**
    * Apply any tab-bar reposition still owed by a bookmark/state restore
    * ({@link #restoreBottomTabs}) that no reposition-capable caller consumed this refresh
    * cycle.
    *
    * <p>A Tab whose {@code bottomTabs} is driven only by the viewsheet-level {@code onInit}
    * script has no per-object script to re-assert the value, and {@code onInit}'s run-once
    * guard isn't reset when switching to a named/shared bookmark (only the HOME bookmark calls
    * {@code ViewsheetSandbox.clearInit()}). Nothing would then call {@link
    * inetsoft.report.script.viewsheet.TabVSAScriptable#setBottomTabs}, the sole other consumer
    * of the pending-reposition flag, leaving the tab bar at its stale pre-restore pixel
    * position even though the restored flag itself is correct (Bug #76927).</p>
    *
    * <p>Gated strictly on {@link #isPositionNeedsSync()}, which is only set when a restore
    * (or a design-time script, see {@link #updateDesignPositionNeedsSync()}) actually changed the
    * effective value without repositioning -- the sweep itself never compares positions -- so
    * an ordinary refresh (including the INITIAL_STATE round-trip every runtime open performs)
    * can't fight a tab position the user or a script established (Bug #77179).</p>
    */
   public static void syncPendingBottomTabsPositions(Viewsheet vs) {
      if(vs == null) {
         return;
      }

      for(Assembly assembly : vs.getAssemblies()) {
         if(!(assembly instanceof TabVSAssembly tab) ||
            !(tab.getVSAssemblyInfo() instanceof TabVSAssemblyInfo tabInfo) ||
            !tabInfo.isPositionNeedsSync())
         {
            continue;
         }

         boolean bottomTabs = tabInfo.isBottomTabs();
         repositionForBottomTabs(tabInfo, vs, bottomTabs);
         // scaled space: the scale pass already ran this cycle, so fix the layout
         // positions the object model actually serializes
         repositionForBottomTabsInScaledSpace(tabInfo, vs, bottomTabs);
         tabInfo.clearPositionNeedsSync();
      }
   }

   /**
    * True if {@code child}'s container is a tab in bottom-tabs mode. Used by
    * exports to gate the flush-to-tab-bar shift for shrunk children.
    */
   public static boolean isInBottomTabs(VSAssembly child) {
      if(child == null) {
         return false;
      }

      VSAssembly container = child.getContainer();

      return container instanceof TabVSAssembly tab &&
         tab.getVSAssemblyInfo() instanceof TabVSAssemblyInfo tabInfo &&
         tabInfo.isBottomTabs();
   }

   /**
    * Reset runtime values.
    */
   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();

      labelsValue.setRValue(null);
      selectedValue.setRValue(null);
      // Not cleared: onInit sets bottomTabs once; the run-once guard prevents re-application
      // on refresh. rValue is reset by bookmark load (parseStateContent) or session restart.
      // Also, setting bottomTabs moves the tab bar and its children (repositionForBottomTabs),
      // so clearing only the flag would desync it from the positions (Bug #82199).
   }

   /**
    * override.
    * Get size scale ratio of this assembly.
    */
   @Override
   public Point2D.Double getSizeScale(Point2D.Double scaleRatio) {
      return new Point2D.Double(scaleRatio.x, 1);
   }

   @Override
   protected void setDefaultFormat(boolean border) {
      super.setDefaultFormat(border);
      VSCompositeFormat format = getFormat();
      format.getDefaultFormat().setAlignmentValue(StyleConstants.H_CENTER |
                                                  StyleConstants.V_CENTER);
   }

   public boolean isRoundTopCornersOnly() {
      return roundTopCornersOnly;
   }

   public void setRoundTopCornersOnly(boolean roundTopCornersOnly) {
      this.roundTopCornersOnly = roundTopCornersOnly;

      if(roundTopCornersOnly) {
         this.roundBottomCornersOnly = false;
      }
   }

   /**
    * Returns the effective {@code bottomTabs} value: the runtime (script-set) value
    * if present, otherwise the design-time value. Use this method in all layout,
    * export, and rendering paths. Callers that specifically need the raw design-time
    * value (e.g. property dialog editors) should use {@link #getBottomTabsValue()}
    * instead.
    */
   public boolean isBottomTabs() {
      Object rval = bottomTabs.getRValue();
      return rval != null ? Boolean.parseBoolean(rval.toString()) : getBottomTabsValue();
   }

   /**
    * Raw rValue setter. Used by the tab's own script ({@link
    * inetsoft.report.script.viewsheet.TabVSAScriptable}), which handles its own reposition
    * side effect based on whether the value actually changed. Bookmark/state restore must use
    * {@link #restoreBottomTabs} instead -- it doesn't reposition, so it needs to flag that a
    * reposition is still owed.
    */
   public void setBottomTabs(boolean bottomTabs) {
      this.bottomTabs.setRValue(bottomTabs);
   }

   /**
    * Restore the bottomTabs rValue from bookmark/state content (see
    * {@link inetsoft.uql.viewsheet.TabVSAssembly#parseStateContent}). Unlike
    * {@link #setBottomTabs}, this never repositions the tab bar -- pixel positions aren't part
    * of bookmark state -- so it marks {@link #isPositionNeedsSync()} to tell the next
    * reposition-capable caller that a reposition is still owed even though, from that caller's
    * point of view, the value may appear unchanged (e.g. the tab's own script re-running on
    * every refresh with a value that already matches the just-restored rValue).
    *
    * <p>The flag is raised only when the restored value differs from the effective value
    * before the restore: an equal value means the current pixel positions already belong to
    * it, so no reposition is owed. This matters because every runtime open writes the
    * INITIAL_STATE bookmark from the live viewsheet and immediately parses it back; flagging
    * unconditionally made the open-time sweep re-anchor every tab, moving non-flush layouts
    * and undoing onInit/onLoad position changes (Bug #77179). The flag is sticky -- an equal
    * restore never clears one raised earlier (e.g. by a preceding restore in the same open, or
    * by a design-time script, see {@link #updateDesignPositionNeedsSync()}).</p>
    */
   public void restoreBottomTabs(boolean bottomTabs) {
      boolean changed = isBottomTabs() != bottomTabs;
      this.bottomTabs.setRValue(bottomTabs);

      if(changed) {
         positionNeedsSync = true;
      }
   }

   /**
    * Check whether a runtime (script or restored) value overrides the design value of
    * bottomTabs.
    */
   public boolean hasBottomTabsOverride() {
      return isBottomTabs() != getBottomTabsValue();
   }

   /**
    * Drop the runtime bottomTabs value so the effective value is the design value again, and
    * clear the pending-reposition flag since the pixel positions are laid out for the design
    * value (Bug #82256). Note that {@code setBottomTabsValue(getBottomTabsValue())} does not
    * do this, {@link DynamicValue#setDValue} keeps the rvalue when the design value is
    * unchanged.
    */
   public void clearBottomTabsRuntimeValue() {
      bottomTabs.setRValue(null);
      positionNeedsSync = false;
   }

   /**
    * Mark that the bottomTabs rValue was changed without a matching reposition, so the next
    * runtime script run or open-time sweep settles it. Design-time scripts use {@link
    * #updateDesignPositionNeedsSync()}, which also clears a flag that is no longer owed.
    */
   public void markPositionNeedsSync() {
      positionNeedsSync = true;
   }

   /**
    * Design-time counterpart of {@link #restoreBottomTabs}:
    * in a design (non-runtime) viewsheet the pixel positions are laid out for the design value
    * ({@link #getBottomTabsValue()}) -- the property dialog repositions for it and design-time
    * scripts never move anything -- so a reposition is owed exactly when the effective value
    * ({@link #isBottomTabs()}, which a design-time script's rValue overrides) differs from it.
    * Sets or clears {@link #isPositionNeedsSync()} accordingly. Used by
    * {@link inetsoft.report.script.viewsheet.TabVSAScriptable#setBottomTabs} in a design
    * sandbox, so the flag carried into Composer Preview is neither lost nor stale (Bug #77179).
    * (The tab property dialog can simply clear the flag after its reposition: changing the
    * dValue via {@link #setBottomTabsValue} drops any rValue, so the effective value is then
    * the design value it repositioned for.)
    */
   public void updateDesignPositionNeedsSync() {
      positionNeedsSync = isBottomTabs() != getBottomTabsValue();
   }

   /**
    * True if the tab bar and its children's pixel positions may not match {@link
    * #isBottomTabs()}: the bottomTabs rValue was changed without a matching reposition, either
    * by a restore that changed it (e.g. from a bookmark, see {@link #restoreBottomTabs}) or at
    * design time, where a script's rValue differs from the design value the positions were laid
    * out for (see {@link #markPositionNeedsSync()} and {@link #updateDesignPositionNeedsSync()}).
    */
   public boolean isPositionNeedsSync() {
      return positionNeedsSync;
   }

   /**
    * Clear the pending-reposition flag once the tab bar and children have been repositioned to
    * match the current bottomTabs value.
    */
   public void clearPositionNeedsSync() {
      positionNeedsSync = false;
   }

   public boolean isRoundBottomCornersOnly() {
      return roundBottomCornersOnly;
   }

   public void setRoundBottomCornersOnly(boolean roundBottomCornersOnly) {
      this.roundBottomCornersOnly = roundBottomCornersOnly;

      if(roundBottomCornersOnly) {
         this.roundTopCornersOnly = false;
      }
   }

   private ClazzHolder<String[]> labelsValue = new ClazzHolder<>();
   private DynamicValue selectedValue = new DynamicValue();
   private boolean roundTopCornersOnly = true;
   private DynamicValue bottomTabs = new DynamicValue();
   private boolean roundBottomCornersOnly;
   // runtime-only: not written to asset/bookmark XML (see writeAttributes/parseAttributes),
   // not touched by resetRuntimeValues() -- must survive across a refresh so the reposition
   // owed by a bookmark restore isn't lost before the tab's script re-runs. Also set at design
   // time when a script's rValue differs from the design value (updateDesignPositionNeedsSync),
   // and carried by the viewsheet clone into Composer Preview.
   private transient boolean positionNeedsSync;

   public static final TableDataPath ACTIVE_TAB_PATH =
      new TableDataPath(-1, TableDataPath.DETAIL);

   private static final Logger LOG =
      LoggerFactory.getLogger(TabVSAssemblyInfo.class);
}
