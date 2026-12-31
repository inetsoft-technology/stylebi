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

import inetsoft.report.*;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.internal.AssemblyInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.Tool;
import inetsoft.util.css.*;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import java.awt.*;
import java.awt.geom.Point2D;
import java.io.PrintWriter;
import java.util.List;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * VSAssemblyInfo, the assembly info of a view sheet assembly. It implements
 * the common APIs of all the descendant assembly infos.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class VSAssemblyInfo extends AssemblyInfo implements FloatableVSAssemblyInfo {
   /**
    * Constructor.
    */
   public VSAssemblyInfo() {
      super();

      this.enabledValue = new DynamicValue("true", XSchema.BOOLEAN);
      this.visibleValue = new DynamicValue("show", XSchema.INTEGER,
         new int[] {VSAssembly.ALWAYS_SHOW, VSAssembly.ALWAYS_SHOW,
                    VSAssembly.ALWAYS_HIDE, VSAssembly.ALWAYS_HIDE,
                    VSAssembly.HIDE_ON_PRINT},
         new String[] {"true", "show", "false", "hide",
                       "hide on print and export"});
      this.layoutVisibleValue = new DynamicValue("", XSchema.INTEGER,
         new Integer[] {VSAssembly.NONE_CHANGED, VSAssembly.ALWAYS_SHOW, VSAssembly.ALWAYS_HIDE});
      setPrimary(true);
      fmtInfo = new FormatInfo();

      // default Sort Column is invisible
      setActionVisible("D_Sort Column", false);
      // don't force toolbar to be always visible
      setActionVisible("Toolbar:fixed", false);

      setActionVisible("Condition", "true".equals(
         SreeEnv.getProperty("viewsheet.viewer.advancedFeatures")));
      setActionVisible("Highlight", "true".equals(
         SreeEnv.getProperty("viewsheet.viewer.advancedFeatures")));
      // For Bug #7866, WHO requires no selection on maps due to requirements on disputed
      // borders.  The borders of the shapes cannot have solid lines on them.  This
      // seemed to be the best available feature to satisfy this requirement in near term.
      setActionVisible("MapSelectionEnabled", "true".equals(
         SreeEnv.getProperty("map.selection.enabled")));
      boolean annotationsVisible = !"true".equals(SreeEnv.getProperty("annotations.disabled"));
      setActionVisible("Annotation", annotationsVisible);
      setActionVisible("Annotate Cell", annotationsVisible);
      setActionVisible("Annotate Component", annotationsVisible);
      setActionVisible("Annotate Point", annotationsVisible);
   }

   /**
    * Get the class.
    * @return the class of the assembly.
    */
   public String getClassName() {
      return cls;
   }

   /**
    * Set the class.
    * @param cls the specified class.
    */
   public void setClassName(String cls) {
      this.cls = cls;
   }

   /**
    * Check if script is enabled or not.
    */
   public boolean isScriptEnabled() {
      return scriptEnabled;
   }

   /**
    * Set the script is enabled or not.
    */
   public void setScriptEnabled(boolean enable) {
      this.scriptEnabled = enable;
   }

   /**
    * Check if the assembly is temporary added for vs wizard,
    * and will be removed after exit vs wizard.
    * @return <tt>true</tt> if temporary, <tt>false</tt> otherwise.
    */
   public boolean isWizardTemporary() {
      return wizardTemporary;
   }

   /**
    * Set if the assembly is temporary added for vs wizard,
    * and will be removed after exit vs wizard.
    */
   public void setWizardTemporary(boolean wizardTemporary) {
      this.wizardTemporary = wizardTemporary;
   }

   /**
    * Check if this assembly is being editing in vs object wizard.
    */
   public boolean isWizardEditing() {
      return wizardEditing;
   }

   /**
    * Set this assembly is being editing status in vs object wizard,
    * and will be removed after exit vs object wizard.
    */
   public void setWizardEditing(boolean wizardEditing) {
      this.wizardEditing = wizardEditing;
   }

   /**
    * Set the parent viewsheet.
    * @param vs the specified viewsheet.
    */
   public void setViewsheet(Viewsheet vs) {
      this.vs = vs;
   }

   /**
    * Get the parent viewsheet.
    * @return the parent viewsheet.
    */
   public Viewsheet getViewsheet() {
      return vs;
   }

   /**
    * Get the enabled value.
    * @return the enabled value of this assembly info.
    */
   public String getEnabledValue() {
      return enabledValue.getDValue();
   }

   /**
    * Set the enabled value to this assembly info.
    * @param enabledValue the specified enabled value.
    */
   public void setEnabledValue(String enabledValue) {
      this.enabledValue.setDValue(enabledValue);
   }

   /**
    * Get the javascript attached to this assembly.
    */
   public String getScript() {
      return script;
   }

   /**
    * Set the javascript attached to this chart. The script is executed to
    * modify the EGraph before the chart is rendered.
    */
   public void setScript(String script) {
      this.script = script;
   }

   /**
    * Get the Hyperlink.Ref.
    * @return the Hyperlink.Ref value.
    */
   public Hyperlink.Ref getHyperlinkRef() {
      return ref;
   }

   @Override
   public void setName(String name) {
      // clear cached name on renaming
      if(!Tool.equals(name, getName())) {
         setAbsoluteName2(null);
      }

      super.setName(name);
   }

   /**
    * Get the absolute name of this assembly.
    * @return the absolute name of this assembly.
    */
   @Override
   public String getAbsoluteName() {
      Viewsheet vs = getViewsheet();
      String pname = (vs == null) ? null : vs.getAbsoluteName();
      return (pname == null) ? getName() : pname + "." + getName();
   }

   /**
    * Get the absolute name of this assembly. By using this name, we may cache
    * the original name of this assembly when renaming it.
    * @return the absolute name of this assembly.
    */
   public String getAbsoluteName2() {
      return (aname != null) ? aname : getAbsoluteName();
   }

   /**
    * Update absoluteName2 for embedded viewsheet.
    */
   public void setAbsoluteName2(String name) {
      aname = name;
   }

   /**
    * Get the object css default type.
    */
   public String getObjCSSType() {
      // need to be override
      return null;
   }

   /**
    * Check if this assembly is embedded.
    * @return <tt>true</tt> if embedded, <tt>false</tt> otherwise.
    */
   public boolean isEmbedded() {
      Viewsheet vs = getViewsheet();
      return vs != null && vs.isEmbedded();
   }

   /**
    * Check if the assembly is enabled.
    * @return <tt>true</tt> if enabled, <tt>false</tt> otherwise.
    */
   public boolean isEnabled() {
      return (Boolean) enabledValue.getRuntimeValue(true);
   }

   /**
    * Set the enabled status. This is combined with the dynamic enabled property
    * to determine if an assembly is enabled. This assembly is enabled only if
    * both are true.
    */
   public void setEnabled(boolean enabled) {
      enabledValue.setRValue(enabled);
   }

   /**
    * Get the format.
    * @return the format of this assembly info.
    */
   public VSCompositeFormat getFormat() {
      return fmtInfo.getFormat(OBJECTPATH);
   }

   /**
    * Set the format to this assembly info.
    * @param fmt the specified format.
    */
   public void setFormat(VSCompositeFormat fmt) {
      fmtInfo.setFormat(OBJECTPATH, fmt);
   }

   /**
    * Get the format info.
    * @return the format info of this assembly info.
    */
   public FormatInfo getFormatInfo() {
      return fmtInfo;
   }

   /**
    * Set the format info to this assembly info.
    * @param info the specified format info.
    */
   public void setFormatInfo(FormatInfo info) {
      this.fmtInfo = info == null ? new FormatInfo() : info;
   }

   /**
    * Get run time hyperlink.
    * @return the run time hyperlink.
    */
   public Hyperlink getHyperlink() {
      return linkValue.getRValue();
   }

   /**
    * Set run time hyperlink.
    * @param link the runtime specified hyperlink.
    */
   public void setHyperlink(Hyperlink link) {
      this.linkValue.setRValue(link);
   }

   /**
    * Get design time hyperlink.
    * @return the design time hyperlink.
    */
   public Hyperlink getHyperlinkValue() {
      return linkValue.getDValue();
   }

   /**
    * Set design time hyperlink.
    * @param link the design time specified hyperlink.
    */
   public void setHyperlinkValue(Hyperlink link) {
      this.linkValue.setDValue(link);
   }

   /**
    * Set hyperlink ref.
    */
   public void setHyperlinkRef(Hyperlink.Ref ref) {
      this.ref = ref;
   }

   /**
    * Get the visible value.
    * @return the visible value of this assembly info.
    */
   public String getVisibleValue() {
      return visibleValue.getDValue();
   }

   /**
    * Set the visible value to this assembly info.
    * @param visibleValue the specified visible value.
    */
   public void setVisibleValue(String visibleValue) {
      this.visibleValue.setDValue(visibleValue);
   }

   /**
    * Set the visible value to this assembly info.
    * @param visibleValue the specified visible value when appling vslayout.
    */
   public void setLayoutVisible(int visibleValue) {
      this.layoutVisibleValue.setRValue(visibleValue);
   }

   /**
    * Check if the assembly is visible.
    */
   @Override
   public boolean isVisible() {
      return isVisible(false);
   }

   /**
    * Check if the assembly is visible.
    * @param print <tt>true</tt> if is print mode, <tt>false</tt> otherwise.
    * @return <tt>true</tt> if visible, <tt>false</tt> otherwise.
    */
   public boolean isVisible(boolean print) {
      Object layoutVal = layoutVisibleValue.getRuntimeValue(true);

      if(layoutVal instanceof Integer && ((Integer) layoutVal) != VSAssembly.NONE_CHANGED) {
         return ((Integer) layoutVal) == VSAssembly.ALWAYS_SHOW;
      }

      return isVisibleWithoutLayout(print);
   }

   /**
    * Check if the assembly is visible by its own settings, whatever a device or print layout shows.
    * @param print <tt>true</tt> if is print mode, <tt>false</tt> otherwise.
    */
   public boolean isVisibleWithoutLayout(boolean print) {
      // if the value is boolean, it must have been set by script or variable
      if(visibleValue.getRValue() instanceof Boolean) {
         return (Boolean) visibleValue.getRValue();
      }

      Object rval = visibleValue.getRuntimeValue(true);

      if(!(rval instanceof Integer)) {
         return rval != null;
      }

      int ival = (Integer) rval;

      if(ival == VSAssembly.ALWAYS_SHOW) {
         return print && vs != null && (VSUtil.isTipView(getAbsoluteName(), vs) ||
            VSUtil.isPopComponent(getAbsoluteName(), vs)) || super.isVisible();
      }
      else if(ival == VSAssembly.ALWAYS_HIDE) {
         return false;
      }
      else if(ival == VSAssembly.HIDE_ON_PRINT) {
         return !print && super.isVisible();
      }
      else {
         throw new RuntimeException("Unsupported value found: " + ival);
      }
   }

   /**
    * Set the visible flag.
    * @param visible String representation of visibility.
    */
   public void setVisible(String visible) {
      visibleValue.setRValue(visible);
   }

   /**
    * Check if the VSAssembly is resizable.
    * @return <tt>true</tt> of resizable, <tt>false</tt> otherwise.
    */
   public boolean isResizable() {
      return isEditable();
   }

   /**
    * Get the description.
    * @return the description of the assembly info.
    */
   public String getDescription() {
      return desc;
   }

   /**
    * Set the description to this assembly info.
    * @param desc the specified description.
    */
   public void setDescription(String desc) {
      this.desc = desc;
   }

   /**
    * Get the dynamic property values. Dynamic properties are properties that
    * can be a variable or a script.
    * @return the dynamic values.
    */
   public List<DynamicValue> getDynamicValues() {
      return new ArrayList<>();
   }

   /**
    * Get the dynamic property values for output properties.
    * @return the dynamic values.
    */
   public List<DynamicValue> getOutputDynamicValues() {
      return new ArrayList<>();
   }

   /**
    * Get the view dynamic values.
    * @param all true to include all view dynamic values. Otherwise only the
    * dynamic values need to be executed are returned.
    * @return the view dynamic values.
    */
   public List<DynamicValue> getViewDynamicValues(boolean all) {
      List<DynamicValue> list = new ArrayList<>();

      TableDataPath[] paths = fmtInfo.getPaths();

      // only special paths will be processed
      for(TableDataPath path : paths) {
         if(!all && !isProcessFormat(path)) {
            continue;
         }

         VSCompositeFormat fmt = fmtInfo.getFormat(path);

         if(fmt != null){
            list.addAll(fmt.getDynamicValues());
         }
      }

      list.add(enabledValue);
      list.add(visibleValue);

      return list;
   }

   /**
    * Get the dynamic values of the cell-path formats (anything but the object and title
    * path) that are evaluated per cell, with the cell context and a fallback, when the
    * data is rendered. The sandbox evaluates them without a cell context, so a failure
    * there is not an error of the assembly. These are a subset of
    * {@link #getViewDynamicValues(boolean)}.
    * @return the cell format dynamic values, empty unless the assembly renders cells.
    */
   public List<DynamicValue> getCellFormatDynamicValues() {
      return new ArrayList<>();
   }

   /**
    * Get the dynamic property values for hyperlink.
    * @return the dynamic values.
    */
   public List<DynamicValue> getHyperlinkDynamicValues() {
      List<DynamicValue> list = new ArrayList<>();
      Hyperlink hyperlink = getHyperlink();

      if(hyperlink != null && VSUtil.isScriptValue(hyperlink.getLinkValue())) {
         list.add(hyperlink.getDLink());
      }

      return list;
   }

   /**
    * Check if the dynamic value of the format should be processed.
    */
   protected boolean isProcessFormat(TableDataPath path) {
      return !path.isSpecial() || path.getType() == TableDataPath.TITLE ||
         path.getType() == TableDataPath.OBJECT;
   }

   /**
    * Rename the depended. This method should be called when an assembly or
    * other named variables are renamed. It updates of the dynamic references
    * to use the new name.
    * @param oname the specified old name.
    * @param nname the specified new name.
    */
   public void renameDepended(String oname, String nname, Viewsheet vs) {
      VSUtil.renameDynamicValueDepended(oname, nname, enabledValue, vs);
      VSUtil.renameDynamicValueDepended(oname, nname, visibleValue, vs);

      TableDataPath[] paths = fmtInfo.getPaths();

      for(TableDataPath path : paths) {
         VSCompositeFormat fmt = fmtInfo.getFormat(path);
         fmt.getUserDefinedFormat().renameDepended(oname, nname, vs);
         fmtInfo.setFormat(path, fmt);
      }

      if(getScript() != null) {
         setScript(ComponentScriptRenamer.rename(oname, nname, getScript(), vs,
                                                 this instanceof TabVSAssemblyInfo));
      }
   }

   /**
    * Copy the assembly info.
    * @param info the specified viewsheet assembly info.
    * @return the hint to reset view, data or worksheet data.
    */
   public int copyInfo(VSAssemblyInfo info) {
      return copyInfo(info, true);
   }

   /**
    * Copy the assembly info.
    * @param info the specified viewsheet assembly info.
    * @param deep whether it is simply copy the properties of the parent.
    * @return the hint to reset view, data or worksheet data.
    */
   public int copyInfo(VSAssemblyInfo info, boolean deep) {
      int hint = VSAssembly.NONE_CHANGED;

      // view
      boolean result = copyViewInfo(info, deep);

      if(result) {
         hint = hint | VSAssembly.VIEW_CHANGED;
      }

      // input data
      hint = copyInputDataInfo(info, hint);

      // output data
      result = copyOutputDataInfo(info);

      if(result) {
         hint = hint | VSAssembly.OUTPUT_DATA_CHANGED;
      }

      return hint;
   }

   /**
    * Indicates if the assembly's image is a gif or not.
    */
   public boolean isAnimateGIF() {
      return false;
   }

   /**
    * Copy the view part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   protected boolean copyViewInfo(VSAssemblyInfo info) {
      return copyViewInfo(info, true);
   }

   /**
    * Copy the view part assembly info.
    * @param info the specified viewsheet assembly info.
    * @param deep whether it is simply copy the properties of the parent.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   protected boolean copyViewInfo(VSAssemblyInfo info, boolean deep) {
      boolean result = false;

      if(!Tool.equals(visibleValue, info.visibleValue) ||
         !Tool.equals(isVisible(), info.isVisible()))
      {
         visibleValue = info.visibleValue;
         controlByScript = false;
         result = true;
      }

      if(!Tool.equals(desc, info.desc)) {
         desc = info.desc;
         // needn't reset view
      }

      if(!Tool.equals(vizMark, info.vizMark)) {
         vizMark = info.vizMark;
         // needn't reset view: provenance, copied so a type change cannot modernize legacy content
      }

      if(isPrimary() != info.isPrimary()) {
         setPrimary(info.isPrimary());
         // needn't reset view
      }

      if(!Tool.equals(fmtInfo, info.fmtInfo)) {
         fmtInfo = info.fmtInfo;
         result = true;
      }

      if(!Tool.equals(enabledValue, info.enabledValue) ||
         !Tool.equals(isEnabled(), info.isEnabled()))
      {
         // copy is done int copyOutputData. View needs to be re-evaluated.
         result = true;
      }

      if(!Tool.equals(linkValue, info.linkValue)) {
         linkValue = info.linkValue;
         result = true;
      }

      if(!Tool.equals(pixelpos, info.pixelpos)) {
         pixelpos = info.pixelpos;
         result = true;
      }

      if(!Tool.equals(layoutPosition, info.layoutPosition)) {
         layoutPosition = info.layoutPosition;
         result = true;
      }

      if(!Tool.equals(layoutSize, info.layoutSize)) {
         layoutSize = info.layoutSize;
         result = true;
      }

      if(!Tool.equals(getPixelOffset(), info.getPixelOffset())) {
         setPixelOffset(info.getPixelOffset());
         // the position now comes from the other info, so is only script-set if it was there
         positionByScript = info.positionByScript;
         result = true;
      }

      if(!Tool.equals(getPixelSize(), info.getPixelSize())) {
         setPixelSize(info.getPixelSize());
         result = true;
      }

      if(!Objects.equals(scaledPosition, info.scaledPosition)) {
         scaledPosition = info.scaledPosition;
         result = true;
      }

      if(!Objects.equals(scaledSize, info.scaledSize)) {
         scaledSize = info.scaledSize;
         result = true;
      }

      if(zIndex != info.zIndex) {
         zIndex = info.zIndex;
         result = true;
      }

      if(!Tool.equals(getActionNamesString(), info.getActionNamesString())) {
         actionNames = info.actionNames;
         result = true;
      }

      if(!Tool.equals(padding, info.padding)) {
         padding = info.padding;
         result = true;
      }

      if(userPadding != info.userPadding) {
         userPadding = info.userPadding;
         result = true;
      }

      if(userSize != info.userSize) {
         userSize = info.userSize;
         result = true;
      }

      return result;
   }

   /**
    * Copy the input data part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return new hint.
    */
   protected int copyInputDataInfo(VSAssemblyInfo info, int hint) {
      return hint;
   }

   /**
    * Copy the output data part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   protected boolean copyOutputDataInfo(VSAssemblyInfo info) {
      boolean result = false;

      if(!Tool.equals(enabledValue, info.enabledValue) ||
         isEnabled() != info.isEnabled())
      {
         enabledValue = info.enabledValue;
         result = true;
      }

      if(!Tool.equals(script, info.script)) {
         script = info.script;
         result = true;
      }

      if(!Tool.equals(scriptEnabled, info.scriptEnabled)) {
         scriptEnabled = info.scriptEnabled;
         result = true;
      }

      return result;
   }

   /**
    * Copy the position/size information.
    */
   public void copyLayout(VSAssemblyInfo info) {
      this.setPixelOffset(info.getPixelOffset());
      this.setPixelSize(info.getPixelSize());
   }

   /**
    * Update the info to fill in runtime value.
    * @param vs the specified viewsheet.
    * @param columns the specified column selection.
    */
   public void update(Viewsheet vs, ColumnSelection columns) throws Exception {
      // do nothing
   }

   /**
    * Set the pixel position of this object. If set, it overrides the
    * position determined by the grid.
    */
   public void setPixelPosition(Point pixelpos) {
      this.pixelpos = pixelpos;
   }

   /**
    * Get the pixel position of this object.
    * @return pixel position or null if the position is not explicitly set.
    */
   public Point getPixelPosition() {
      return pixelpos;
   }

   /**
    * Set the pixel position for vslayout.
    */
   public final void setLayoutPosition(Point layoutPosition) {
      this.layoutPosition = layoutPosition;
      this.scaledPosition = null;
   }

   /**
    * Get the pixel position for vslayout.
    */
   public final Point getLayoutPosition() {
      return getLayoutPosition(true);
   }

   public final Point getLayoutPosition(boolean scaled) {
      Point scaledPosition = this.scaledPosition;

      if(scaled && scaledPosition != null) {
         return scaledPosition;
      }

      return layoutPosition;
   }

   /**
    * Set the pixel size for vslayout.
    */
   public final void setLayoutSize(Dimension layoutSize) {
      this.layoutSize = layoutSize;
      this.scaledSize = null;
   }

   /**
    * Get the pixel size for vslayout.
    */
   public final Dimension getLayoutSize() {
      return getLayoutSize(true);
   }

   public final Dimension getLayoutSize(boolean scaled) {
      Dimension scaledSize = this.scaledSize;

      if(scaled && scaledSize != null) {
         return scaledSize;
      }

      return layoutSize;
   }

   public final void setScaledPosition(Point scaledPosition) {
      this.scaledPosition = scaledPosition;
   }

   public final void setScaledSize(Dimension scaledSize) {
      this.scaledSize = scaledSize;
   }

   /**
    * Get position scale ratio of this assembly.
    */
   public Point2D.Double getPositionScale(Point2D.Double scaleRatio) {
      return scaleRatio;
   }

   /**
    * Get size scale ratio of this assembly.
    */
   public Point2D.Double getSizeScale(Point2D.Double scaleRatio) {
      return scaleRatio;
   }

   /**
    * Write attributes.
    * @param writer the specified writer.
    */
   @Override
   protected void writeAttributes(PrintWriter writer) {
      super.writeAttributes(writer);

      if(pixelpos != null) {
         writer.print(" pixelX=\"" + pixelpos.x + "\"");
         writer.print(" pixelY=\"" + pixelpos.y + "\"");
      }

      if(layoutPosition != null) {
         writer.print(" layoutX=\"" + layoutPosition.x + "\"");
         writer.print(" layoutY=\"" + layoutPosition.y + "\"");
      }

      if(layoutSize != null) {
         writer.print(" layoutWidth=\"" + layoutSize.width + "\"");
         writer.print(" layoutHeight=\"" + layoutSize.height + "\"");
      }

      if(padding != null) {
         writer.print(" paddingTop=\"" + padding.top +
                         "\" paddingLeft=\"" + padding.left +
                         "\" paddingBottom=\"" + padding.bottom +
                         "\" paddingRight=\"" + padding.right + "\"");
      }

      writer.print(" userPadding=\"" + isUserPadding() + "\"");

      // only when set, so a box nobody resized keeps its saved form
      if(userSize) {
         writer.print(" userSize=\"true\"");
      }

      writer.print(" zIndex=\"" + zIndex + "\"");
      writer.print(" scriptEnabled=\"" + scriptEnabled + "\"");

      if(vizMark != null) {
         writer.print(" vizMark=\"" + vizMark.value() + "\"");
      }
   }

   /**
    * Parse attributes.
    * @param elem the specified xml element.
    */
   @Override
   protected void parseAttributes(Element elem) {
      super.parseAttributes(elem);

      String xstr = Tool.getAttribute(elem, "pixelX");
      String ystr = Tool.getAttribute(elem, "pixelY");

      if(xstr != null && ystr != null) {
         pixelpos = new Point(Integer.parseInt(xstr), Integer.parseInt(ystr));
      }

      String layoutX = Tool.getAttribute(elem, "layoutX");
      String layoutY = Tool.getAttribute(elem, "layoutY");

      if(layoutX != null && layoutY != null) {
         layoutPosition =
            new Point(Integer.parseInt(layoutX), Integer.parseInt(layoutY));
      }

      String layoutW = Tool.getAttribute(elem, "layoutWidth");
      String layoutH = Tool.getAttribute(elem, "layoutHeight");

      if(layoutW != null && layoutH != null) {
         layoutSize =
            new Dimension(Integer.parseInt(layoutW), Integer.parseInt(layoutH));
      }

      if(Tool.getAttribute(elem, "paddingTop") != null) {
         padding = new Insets(Integer.parseInt(Tool.getAttribute(elem, "paddingTop")),
                              Integer.parseInt(Tool.getAttribute(elem, "paddingLeft")),
                              Integer.parseInt(Tool.getAttribute(elem, "paddingBottom")),
                              Integer.parseInt(Tool.getAttribute(elem, "paddingRight")));
      }

      // absent in files saved before the flag existed; a missing flag means no opinion, and the
      // seed's comparison against the creation default decides
      setUserPadding("true".equalsIgnoreCase(Tool.getAttribute(elem, "userPadding")));
      setUserSize("true".equalsIgnoreCase(Tool.getAttribute(elem, "userSize")));

      String idxStr = Tool.getAttribute(elem, "zIndex");
      zIndex = idxStr == null ? 0 : Integer.parseInt(idxStr);
      String prop = Tool.getAttribute(elem, "scriptEnabled");
      scriptEnabled = !"false".equals(prop);

      // assigned unconditionally: an absent attribute means unmarked, and the load path constructs
      // before it parses, so a conditional read would let a constructor stamp survive a legacy file
      vizMark = VizMark.parse(Tool.getAttribute(elem, "vizMark"));
   }

   /**
    * Write contents.
    * @param writer the specified writer.
    */
   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      if(desc != null) {
         writer.print("<description>");
         writer.print("<![CDATA[" + Tool.cdataText(desc) + "]]>");
         writer.println("</description>");
      }

      if(visibleValue.getDValue() == null) {
         visibleValue.setDValue("" + VSAssembly.ALWAYS_SHOW);
      }

      writer.print("<visible value=\"" + super.isVisible() + "\"");

      if(visibleValue.getRValue() != null) {
         writer.print(" rvalue=\"" + Tool.escape(String.valueOf(visibleValue.getRValue())) + "\"");
      }

      writer.print(">");

      writer.print("<![CDATA[" + Tool.cdataText(visibleValue.getDValue()) + "]]>");
      writer.println("</visible>");

      writer.print("<visible2 value=\"" + this.isVisible() + "\"/>");

      if(enabledValue.getDValue() != null) {
         writer.print("<enabled value=\"" + isEnabled() + "\">");
         writer.print("<![CDATA[" + Tool.cdataText(enabledValue.getDValue()) + "]]>");
         writer.println("</enabled>");
      }

      String absoluteName = getAbsoluteName();

      if(absoluteName != null) {
         writer.print("<absoluteName>");
         writer.print("<![CDATA[" + absoluteName + "]]>");
         writer.println("</absoluteName>");
      }
      writer.print("<embedded embedded=\"" + isEmbedded() + "\" />");

      if(linkValue != null && getHyperlinkValue() != null) {
         writer.print("<hyperLink>");
         getHyperlinkValue().writeXML(writer);
         writer.print("</hyperLink>");
      }

      if(ref != null) {
         writer.print("<hyperLinkRef>");
         ref.writeXML(writer);
         writer.print("</hyperLinkRef>");
      }

      String names = getActionNamesString();

      if(names != null && names.length() > 0) {
         writer.print("<actionNames>");
         writer.print("<![CDATA[" + names + "]]>");
         writer.println("</actionNames>");
      }

      if(script != null) {
         writer.print("<script><![CDATA[" + Tool.cdataText(script) + "]]></script>");
      }

      fmtInfo.writeXML(writer);
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    * @param isSiteAdminImport flag to force into current organization if site admin.
    */
   @Override
   protected void parseContents(Element elem, boolean isSiteAdminImport) throws Exception {
      super.parseContents(elem, isSiteAdminImport);
      Element dnode = Tool.getChildNodeByTagName(elem, "description");

      if(dnode != null) {
         desc = Tool.getValue(dnode);
      }

      Element vnode = Tool.getChildNodeByTagName(elem, "visible");

      if(vnode != null) {
         visibleValue.setDValue(Tool.getValue(vnode));
         String rstr = Tool.getAttribute(vnode, "rvalue");

         // restore the rvalue since the visibility may be checked as part of
         // layout before the dvalue is evaluated
         if(rstr != null) {
            try {
               visibleValue.setRValue(Integer.valueOf(rstr));
            }
            catch(Exception ex) {
               if(rstr.equals("false")) {
                  visibleValue.setRValue(Boolean.FALSE);
               }
            }
         }
      }

      Element enode = Tool.getChildNodeByTagName(elem, "enabled");

      if(enode != null) {
         enabledValue.setDValue(Tool.getValue(enode));
      }

      Element inode = Tool.getChildNodeByTagName(elem, "formatInfo");

      if(inode != null) {
         fmtInfo = new FormatInfo();
         fmtInfo.parseXML(inode);
      }

      Element anode = Tool.getChildNodeByTagName(elem, "absoluteName");
      aname = Tool.getValue(anode);

      // Legacy exports written before bug #74209 serialized a null absoluteName as the
      // string "null". Sanitize it here so old ZIPs import correctly.
      if("null".equals(aname)) {
         aname = null;
      }

      Element lnode = Tool.getChildNodeByTagName(elem, "hyperLink");

      if(lnode != null) {
         Hyperlink link = new Hyperlink();
         link.parseXML((Element) lnode.getFirstChild(), isSiteAdminImport);
         linkValue.setDValue(link);
      }

      Element rnode = Tool.getChildNodeByTagName(elem, "hyperLinkRef");

      if(rnode != null) {
         ref = new Hyperlink.Ref();
         ref.parseXML((Element) rnode.getFirstChild(), isSiteAdminImport);
      }

      Element sNode = Tool.getChildNodeByTagName(elem, "script");

      if(sNode != null) {
         script = Tool.getValue(sNode, true);
      }
   }

   /**
    * Get the string representation.
    * @return the string representation of this assembly info.
    */
   public String toString() {
      return super.toString() + "[" + getAbsoluteName() + "]";
   }

   /**
    * The provenance mark recording the gate in force when this assembly was created. Null means
    * unmarked - legacy or unclaimed content, which no automatic behavior ever touches.
    */
   public VizMark getVizMark() {
      return vizMark;
   }

   /**
    * Set the provenance mark. Only creation and a copy from another info may set this; it records
    * when an assembly was made and is never a user-editable property.
    */
   public void setVizMark(VizMark vizMark) {
      this.vizMark = vizMark;
   }

   /**
    * Clone this object.
    * @return the cloned object.
    */
   @Override
   @SuppressWarnings("MethodDoesntCallSuperMethod")
   public final VSAssemblyInfo clone() {
      return clone(false);
   }

   /**
    * Clone this object.
    * @param shallow <tt>true</tt> to perform shallow clone,
    * <tt>false</tt> to perform deep clone.
    * @return the cloned object.
    */
   public VSAssemblyInfo clone(boolean shallow) {
      try {
         VSAssemblyInfo info = (VSAssemblyInfo) super.clone();

         if(!shallow) {
            info.fmtInfo = fmtInfo.clone();

            if(enabledValue != null) {
               info.enabledValue = (DynamicValue) enabledValue.clone();
            }

            if(visibleValue != null) {
               info.visibleValue = (DynamicValue) visibleValue.clone();
            }

            if(layoutVisibleValue != null) {
               info.layoutVisibleValue = (DynamicValue) layoutVisibleValue.clone();
            }

            if(linkValue != null) {
                info.linkValue = linkValue.clone();
            }

            if(padding != null) {
               info.padding = (Insets) padding.clone();
            }

            info.actionNames = Tool.deepCloneCollection(info.actionNames);
         }

         return info;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone VSAssemblyInfo", ex);
      }

      return null;
   }

   /**
    * Initialize the default format.
    */
   public void initDefaultFormat() {
      setDefaultFormat(false);
   }

   /**
    * Set the default vsobject format.
    */
   protected void setDefaultFormat(boolean border) {
      setDefaultFormat(border, true);
   }

   /**
    * Set the default vsobject format.
    */
   protected void setDefaultFormat(boolean border, boolean setFormat) {
      setDefaultFormat(border, setFormat, false);
   }

   /**
    * Set the default vsobject format.
    */
   protected void setDefaultFormat(boolean border, boolean setFormat, boolean fill) {
      VSCompositeFormat format = new VSCompositeFormat();
      VSCompositeFormat tformat = new VSCompositeFormat();
      VSFormat objfmt = format.getDefaultFormat();
      VSFormat titlefmt = tformat.getDefaultFormat();

      Insets borders = null;

      if(border) {
         borders = new Insets(StyleConstants.THIN_LINE,
                              StyleConstants.THIN_LINE,
                              StyleConstants.THIN_LINE,
                              StyleConstants.THIN_LINE);

         titlefmt.setBordersValue(borders);
      }

      if(setFormat) {
         objfmt.setBordersValue(borders);
         objfmt.setFontValue(getDefaultFont(Font.PLAIN, 11));

         if(fill) {
            objfmt.setBackgroundValue("0xffffff");
         }

         VSCSSFormat objCssFmt = format.getCSSFormat();

         if(getObjCSSType() != null) {
            objCssFmt.setCSSType(getObjCSSType());
         }

         setFormat(format);
      }

      if(this instanceof TitledVSAssemblyInfo) {
         titlefmt.setBackgroundValue(DEFAULT_TITLE_BG);
         titlefmt.setAlignmentValue(StyleConstants.H_LEFT | StyleConstants.V_CENTER);
         titlefmt.setFontValue(getTitleDefaultFont());
         VSCSSFormat cssfmt = tformat.getCSSFormat();

         if(getObjCSSType() != null) {
            cssfmt.setCSSType(getObjCSSType() + CSSConstants.TITLE);
         }

         fmtInfo.setFormat(TITLEPATH, tformat);
      }

      setCSSDefaults();
      // the assembly's own provenance, not the org's: an assembly on an unmarked host seeds the
      // values it will read. The stamp precedes this call (AbstractVSAssembly's two-arg constructor
      // and ViewsheetVSAssemblyInfo's), so `this` already carries whatever mark it will keep.
      seedChromeDefaults(VizContext.of(this));
   }

   /**
    * Seed the chrome values whose default depends on the modern-visualization context: the object
    * border colour, card radius and card surface here, the page background and the chart plot
    * values in the overrides. Called once at creation and again by Modernize on an assembly that
    * already exists, so it must mutate the composites already installed and never install one -
    * installing a fresh composite leaves the new one's USER tier empty and drops an author's
    * formatting.
    *
    * One narrow exception, in CalendarVSAssemblyInfo.applyTo: a show type whose prototype stores no
    * format at a path has no composite to mutate, and the render sites read that path through
    * getFormat(path, false), which synthesises one. It installs where none is stored and drops what
    * it installed when the legacy branch leaves no colour to hold, both guarded on isDefined() so a
    * USER or CSS tier is never touched.
    *
    * Only gate-dependent values belong here. Unconditional creation defaults stay in
    * setDefaultFormat, or Modernize would reset an author's padding, table style and fonts.
    *
    * Called once at creation, and again by Modernize, Revert and reseedAfterRestore - all in this
    * package, which is why this is protected rather than public. A caller that needs only one
    * value back (the padding pane's "follow default" checkbox) gets a narrower seam of its own
    * instead of the whole hook - see resetPadding.
    */
   protected void seedChromeDefaults(VizContext ctx) {
      if(bypassesBaseChrome()) {
         return;
      }

      Color defBorderColor = ctx.modern
         ? VSObjectChromeDefaults.objectBorderColor(ctx) : DEFAULT_BORDER_COLOR;
      BorderColors bcolors = new BorderColors(defBorderColor, defBorderColor,
                                              defBorderColor, defBorderColor);
      int borderRadius = ctx.modern && isCornerSeedTarget()
         ? VSObjectChromeDefaults.cardCornerRadius() : 0;
      VSCompositeFormat titleFormat = fmtInfo.getFormat(TITLEPATH);

      // the title border takes the pre-stylesheet colour: a table's stylesheet colour reaches the
      // object border and never the title border. Predates this work - preserved deliberately.
      if(!installsOwnTitleFormat() && titleFormat != null
         && titleFormat.getDefaultFormat().getBordersValue() != null
         && writesBorderColor(ctx, titleFormat.getDefaultFormat().getBorderColorsValue()))
      {
         titleFormat.getDefaultFormat().setBorderColorsValue(bcolors);
      }

      if(this instanceof TableDataVSAssemblyInfo) {
         CSSStyle style = CSSDictionary.getDictionary().getStyle(
            new CSSParameter("TableStyle", null, null, new CSSAttr("region", "Table")));

         if(style != null && style.isBorderColorDefined()) {
            bcolors = style.getBorderColors();
         }

         if(style != null && style.isBorderRadiusDefined()) {
            borderRadius = style.getBorderRadius();
         }
      }

      VSCompositeFormat objFormat = getFormat();

      if(objFormat != null) {
         if(writesBorderColor(ctx, objFormat.getDefaultFormat().getBorderColorsValue())) {
            objFormat.getDefaultFormat().setBorderColorsValue(bcolors);
         }

         objFormat.getDefaultFormat().setRoundCornerValue(borderRadius);
      }

      seedCardSurface(ctx);
   }

   /**
    * Writes the default colours of a mark that was just changed on an export copy, and nothing that
    * moves the layout: sizes and paddings stay as they are. (#85033)
    */
   final void reseedColors(VizContext ctx) {
      Dimension size = getPixelSize();
      Insets padding = getPadding();
      VSCompositeFormat before = getFormat() == null ? null : getFormat().clone();
      seedColors(ctx);
      setPixelSize(size);
      setPadding(padding);

      if(before != null) {
         for(TableDataPath path : getFormatInfo().getPaths()) {
            // the sheet's format is copied here by updateCSSFormat, which every export runs
            if(!OBJECTPATH.equals(path) && !SHEETPATH.equals(path)) {
               followObject(getFormatInfo().getFormat(path).getDefaultFormat(), before, getFormat());
            }
         }

         replaceItemFormats(lightItemFormats(before));
      }
   }

   /**
    * Replaces the dark ink that a view run left in the items of a list by the light one, see
    * the dark ink of the cell format. Nothing else of an item format changes.
    */
   final void lightenItemInk() {
      VSCompositeFormat cell =
         getFormatInfo().getFormat(new TableDataPath(-1, TableDataPath.DETAIL));

      if(cell == null) {
         return;
      }

      Map<VSCompositeFormat, VSCompositeFormat> copies = new IdentityHashMap<>();
      String dark = VSObjectChromeDefaults.darkForegroundValue();

      replaceItemFormats(format -> {
         if(format == null || !dark.equals(format.getDefaultFormat().getForegroundValue())) {
            return format;
         }

         // a copy, as the clone of an assembly info shares the formats with the original
         return copies.computeIfAbsent(format, original -> {
            VSCompositeFormat copy = original.clone();
            VSFormat ink = cell.getDefaultFormat();
            copy.getDefaultFormat().setForegroundValue(ink.getForegroundValue(),
                                                       ink.isForegroundValueDefined());
            copy.getDefaultFormat().setForeground(null, false);
            return copy;
         });
      });
   }

   /**
    * The seeds reseedColors runs. A type puts back what else they write that moves the layout.
    */
   protected void seedColors(VizContext ctx) {
      seedChromeDefaults(ctx);
   }

   /**
    * Replaces the formats a view run left in the items of a list, for a type that has them.
    */
   protected void replaceItemFormats(UnaryOperator<VSCompositeFormat> replacement) {
   }

   /**
    * Moves the object's default colours that FormatInfo.getFormat(path, false) copied into the
    * default format of a part to the object's new ones.
    */
   private static void followObject(VSFormat part, VSCompositeFormat before,
                                    VSCompositeFormat after)
   {
      BorderColors border = after.getBorderColorsValue();
      String ink = after.getForegroundValue();
      String fill = after.getBackgroundValue();

      if(isCopy(part.getBorderColorsValue(), before.getBorderColorsValue(), border)) {
         part.setBorderColorsValue(border, part.isBorderColorsValueDefined());
         part.setBorderColors(after.getBorderColors(), false);
      }
      else if(part.isBorderColorsValueDefined()) {
         // a copy from before the part had its own, which would win over it
         part.setBorderColors(null, false);
      }

      if(isCopy(part.getForegroundValue(), before.getForegroundValue(), ink)) {
         part.setForegroundValue(ink, part.isForegroundValueDefined());
         part.setForeground(after.getForeground(), false);
      }

      if(isCopy(part.getBackgroundValue(), before.getBackgroundValue(), fill)) {
         part.setBackgroundValue(fill, part.isBackgroundValueDefined());
         part.setBackground(after.getBackground(), false);
      }
   }

   private static boolean isCopy(Object part, Object before, Object after) {
      return part != null && part.equals(before) && !before.equals(after);
   }

   /**
    * Makes copies of item formats, as the clone of an assembly info shares them with the original,
    * whose default colours are the light ones. Items that share a format share its copy. User and
    * CSS colours are not written, so they stay.
    */
   private UnaryOperator<VSCompositeFormat> lightItemFormats(VSCompositeFormat before) {
      Map<VSCompositeFormat, VSCompositeFormat> copies = new IdentityHashMap<>();
      VSCompositeFormat cell =
         getFormatInfo().getFormat(new TableDataPath(-1, TableDataPath.DETAIL));

      return format -> format == null ? null : copies.computeIfAbsent(format, original -> {
         VSCompositeFormat copy = original.clone();
         VSFormat def = copy.getDefaultFormat();
         followObject(def, before, getFormat());

         if(cell != null && VSObjectChromeDefaults.darkForegroundValue()
            .equals(def.getForegroundValue()))
         {
            VSFormat ink = cell.getDefaultFormat();
            def.setForegroundValue(ink.getForegroundValue(), ink.isForegroundValueDefined());
            def.setForeground(null, false);
         }

         return copy;
      });
   }

   /**
    * Whether the seed writes its border colour over the stored default-tier one. Modern always
    * does, as do creation and a Revert. A legacy restore writes the legacy colour only over a
    * value modern wrote (stale modern chrome from a bookmark), so a classic asset keeps the colour
    * it stored (0x888888 on the Examples selection lists) and a stored null stays null, as on main.
    * Varies with: the mark (modern), Revert (transition), creation vs restore.
    */
   private static boolean writesBorderColor(VizContext ctx, BorderColors current) {
      return writesBorderColor(ctx, VSObjectChromeDefaults.holdsModernBorder(current));
   }

   /**
    * The same rule for a seed that knows which stored values its own modern branch writes.
    * @param holdsModern whether the stored default-tier colour is one the modern branch wrote.
    */
   protected static boolean writesBorderColor(VizContext ctx, boolean holdsModern) {
      return ctx.modern || ctx.transition || !ctx.restore || holdsModern;
   }

   /**
    * Seed the card surface: the modern card (white with a hairline in light, the tint in dark),
    * the legacy frame on a Revert.
    * A selection container child takes no tint, and an ad hoc filter keeps its own surface.
    */
   public void seedCardSurface(VizContext ctx) {
      VSCompositeFormat objFormat = getFormat();

      if(objFormat == null || !isCornerSeedTarget() ||
         this instanceof SelectionVSAssemblyInfo selection && selection.isAdhocFilter())
      {
         return;
      }

      VSFormat def = objFormat.getDefaultFormat();

      // the container is the card; its separators stay
      if(isInSelectionContainer()) {
         if(ctx.modern || ctx.transition) {
            def.setBackgroundValue(null);
            def.setAlphaValue(100);
         }
      }
      else if(ctx.modern) {
         VSObjectChromeDefaults.seedModernCard(def, ctx);
      }
      // only a Revert, so a restored legacy asset keeps its stored widths
      else if(ctx.transition) {
         def.setBackgroundValue(null);
         def.setAlphaValue(100);
         def.setBordersValue(legacyObjectBorders());
      }
   }

   /**
    * The object border widths a gate-off creation installs, which Revert writes back.
    */
   protected Insets legacyObjectBorders() {
      return null;
   }

   /**
    * Whether a selection container holds this assembly.
    */
   public boolean isInSelectionContainer() {
      Viewsheet vs = getViewsheet();

      if(vs == null) {
         return false;
      }

      Assembly[] assemblies = vs.getAssemblies();

      if(assemblies == null) {
         return false;
      }

      for(Assembly assembly : assemblies) {
         if(assembly instanceof CurrentSelectionVSAssembly container) {
            String[] children = container.getAssemblies();

            if(children != null && Arrays.asList(children).contains(getName())) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Whether this assembly type takes the modern card-corner seed. Data and selection surfaces read as
    * cards, as does Slider (form-input modernization, tracked as its own follow-on project); other
    * outputs, containers, shapes and annotations do not. An explicit positive list, not a base-class
    * check — TimeSliderVSAssemblyInfo is listed by name because a check on its base class would
    * sweep in the other SelectionVSAssemblyInfo types.
    * Calendar is absent by design: it overrides initDefaultFormat and carries its own radius.
    * The other form-input types (CheckBox, ComboBox, RadioButton, Spinner, Submit, TextInput) are not
    * listed here — they bypass this hook entirely (see bypassesBaseChrome()) and seed their own
    * modern-gated round corner directly in their own setDefaultFormat() override.
    */
   boolean isCornerSeedTarget() {
      return this instanceof TableDataVSAssemblyInfo    // table, crosstab, calc table, embedded table
         || this instanceof ChartVSAssemblyInfo
         || this instanceof SelectionListVSAssemblyInfo
         || this instanceof SelectionTreeVSAssemblyInfo
         || this instanceof CurrentSelectionVSAssemblyInfo
         || this instanceof SliderVSAssemblyInfo
         || this instanceof TimeSliderVSAssemblyInfo;
   }

   /**
    * Whether this type installs its own object format without routing through the base, in which
    * case the base chrome seeds never applied to it at creation and must not be applied to it later.
    * Seven of these override setDefaultFormat without calling super and hardcode DEFAULT_BORDER_COLOR.
    * Calendar takes a different route to the same consequence: its initDefaultFormat() never calls
    * setDefaultFormat at all, so the hook never ran for it at creation either. TabVSAssemblyInfo takes
    * a third route: it does call super, but then overwrites the object border colour and round corner
    * with its own values, so the hook's writes are always clobbered at creation and must not be applied
    * later either. An explicit negative list, for the same reason isCornerSeedTarget() is an explicit
    * positive one.
    *
    * The real invariant this predicate (together with installsOwnTitleFormat()) protects: does this
    * type write, after super, any value the hook also writes? Find the candidate set with
    * grep -rn "setRoundCornerValue\|setBorderColorsValue" core/src/main/java/inetsoft/uql/viewsheet/internal/
    * and check each hit's type against both predicates below.
    */
   private boolean bypassesBaseChrome() {
      return this instanceof CheckBoxVSAssemblyInfo
         || this instanceof ComboBoxVSAssemblyInfo
         || this instanceof RadioButtonVSAssemblyInfo
         || this instanceof SpinnerVSAssemblyInfo
         || this instanceof SubmitVSAssemblyInfo
         || this instanceof TextInputVSAssemblyInfo
         || this instanceof TextVSAssemblyInfo
         || this instanceof CalendarVSAssemblyInfo
         || this instanceof TabVSAssemblyInfo;
   }

   /**
    * Whether this type installs its own TITLEPATH composite after the base installed one, discarding
    * the base's title chrome, or otherwise overwrites the base's title border in place after super.
    * The hook must not colour a title border it does not own: at creation the base's colour is either
    * thrown away or overwritten for these types, so writing it later would make a modernized assembly
    * differ from a freshly created one. TimeSliderVSAssemblyInfo overwrites the base's existing
    * TITLEPATH composite in place, forcing a hardcoded bottom-only 0xc0c0c0 border.
    */
   private boolean installsOwnTitleFormat() {
      return this instanceof ChartVSAssemblyInfo
         || this instanceof MaxModeSelectionVSAssemblyInfo;
   }

   /**
    * Get the enabled status dynamic value.
    * @return the enabled status dynamic value.
    */
   protected DynamicValue getEnabledDynamicValue() {
      return enabledValue;
   }

   /**
    * Return stack order.
    */
   public int getZIndex() {
      return zIndex;
   }

   /**
    * Set stack order.
    */
   public void setZIndex(int zIndex) {
      this.zIndex = zIndex;
   }

   /**
    * The look slots Modernize reads and resets: every stored format path, plus the padding.
    */
   protected List<ChromeSlot> chromeSlots() {
      List<ChromeSlot> slots = new ArrayList<>();

      for(TableDataPath path : getFormatInfo().getPaths()) {
         slots.addAll(FormatChromeSlots.forPath(path, prop -> true, resetsWholeFont(path)));
      }

      slots.add(paddingSlot());
      return slots;
   }

   /**
    * Whether the reset clears an author font at this path whole, rather than keeping its size and
    * style. Titles do.
    */
   protected boolean resetsWholeFont(TableDataPath path) {
      return TITLEPATH.equals(path);
   }

   static ChromeSlot paddingSlot() {
      return paddingSlot(true);
   }

   static ChromeSlot paddingSlot(boolean residueEligible) {
      return ChromeSlot.tiered("padding", false, residueEligible, VSAssemblyInfo::isUserPadding,
                               info -> false, VSAssemblyInfo::getPadding,
                               VSAssemblyInfo::getPadding,
                               info -> info.setUserPadding(false),
                               VSAssemblyInfo::resetPaddingSlot);
   }

   // the fresh padding, as some seeds write none
   private static void resetPaddingSlot(VSAssemblyInfo info, VSAssemblyInfo fresh) {
      info.setUserPadding(false);

      if(fresh != null && fresh.getPadding() != null) {
         info.setPadding((Insets) fresh.getPadding().clone());
      }

      // a format.css class or ID the fresh instance lacks still wins
      if(info.isCssPaddingDefined()) {
         info.resetPadding(VizContext.of(info));
      }
   }

   /**
    * Get the padding space around the chart (between border and chart).
    */
   public Insets getPadding() {
      return padding;
   }

   /**
    * Set the padding space around the chart (between border and chart).
    */
   public void setPadding(Insets padding) {
      this.padding = padding;
   }

   /**
    * Whether the author set the padding. Surfaced in the property dialog as the padding pane's
    * follow-the-default checkbox, inverted.
    */
   public boolean isUserPadding() {
      return userPadding;
   }

   /**
    * Set whether the padding was set by the author.
    */
   public void setUserPadding(boolean userPadding) {
      this.userPadding = userPadding;
   }

   /**
    * Whether an author set this box's size, so the density size rules leave it alone.
    */
   public boolean isUserSize() {
      return userSize;
   }

   /**
    * Set whether the size was set by the author.
    */
   public void setUserSize(boolean userSize) {
      this.userSize = userSize;
   }

   /**
    * Whether this type takes a density default size from the seed. Overridden by the types that
    * have one.
    */
   public boolean takesDensitySize() {
      return false;
   }

   /**
    * Whether the density size rule owns this box's size.
    */
   public boolean followsDensitySize() {
      return false;
   }

   /**
    * The size this type takes when nobody has an opinion, or null for a type without one.
    */
   protected Dimension defaultSize(VizContext ctx) {
      return null;
   }

   /**
    * Whether density owns only this type's height, so its width is always the author's.
    */
   public boolean densitySizeIsHeightOnly() {
      return false;
   }

   /**
    * Whether a size change is the author's claim on the box: the height alone when density owns
    * only the height, either dimension otherwise, unless a type narrows it.
    */
   public boolean isAuthorSizeChange(Dimension before, Dimension after) {
      return densitySizeIsHeightOnly() ? before.height != after.height : !before.equals(after);
   }

   /**
    * Whether an unticked "follow the default density" answer claims the box only while it would
    * still follow the density. False by default: any unticked answer is the author's claim.
    */
   public boolean isUntickClaimOnlyWhileFollowing() {
      return false;
   }

   /**
    * Return the box to its density size and drop the author's claim on it.
    */
   public void resetSize(VizContext ctx) {
      Dimension size = defaultSize(ctx);

      if(size == null) {
         return;
      }

      setUserSize(false);
      setPixelSize(size);
   }

   /**
    * Write this type's density size. Runs at creation and on a dashboard density change only, not
    * on a restore, Modernize or Revert. Empty for a type with no size rule, or whose rule runs in
    * seedChromeDefaults.
    */
   protected void seedDensitySize(VizContext ctx) {
   }

   /**
    * Whether a format.css class set this assembly's padding. setCSSDefaults writes it before the
    * seed runs and there is no tier to record it in, so the dictionary is asked directly.
    */
   protected boolean isCssPaddingDefined() {
      VSCompositeFormat objFormat = getFormat();

      if(objFormat == null) {
         return false;
      }

      return CSSDictionary.getDictionary()
         .isPaddingDefined(objFormat.getCSSFormat().getCSSParam());
   }

   /**
    * Whether the seed owns the card inset. An author's padding and a format.css class's are never
    * replaced. An unmarked assembly keeps what it holds unless this is a Modernize or Revert: an
    * open or restore of a classic dashboard runs the seed too, and a padding that did not come
    * from the property dialog (a wizard's, a script's, an older file's) carries no userPadding
    * flag, so writing the legacy default there would flatten it. Creation needs no write, since
    * the field and each type's setDefaultFormat already hold the legacy value.
    *
    * The trade-off: an unmarked assembly cannot tell such a padding from a stale modern one, so a
    * bookmark taken while it was marked and restored after a Revert keeps the modern inset. Other
    * seeded chrome (colours, fonts) is still reset by that restore.
    */
   protected boolean seedsPadding(VizContext ctx) {
      return (ctx.modern || ctx.transition) && !isUserPadding() && !isCssPaddingDefined();
   }

   /**
    * The card inset this type takes when nobody has an opinion. Overridden by the types that have
    * one; every other assembly keeps whatever it was constructed with.
    */
   protected Insets defaultPadding(VizContext ctx) {
      return getPadding();
   }

   /**
    * Reset the card inset to whatever "follow the default" means right now. The padding pane's
    * checkbox needs only this write - the full seedChromeDefaults hook also re-runs the card
    * background, the title lane and the colour palette, none of which that checkbox asked for.
    *
    * A format.css class still wins: it already installed its own padding through setCSSDefaults,
    * and this re-reads it live rather than trusting whatever the field currently holds, which is
    * what keeps the checkbox sane after an author had overridden that CSS padding and is now
    * asking to give it back.
    */
   public void resetPadding(VizContext ctx) {
      if(isCssPaddingDefined()) {
         setPadding(CSSDictionary.getDictionary()
                       .getPadding(getFormat().getCSSFormat().getCSSParam()));
         return;
      }

      setPadding(defaultPadding(ctx));
   }

   /**
    * Fire binding changed event.
    */
   protected void fireBindingEvent() {
      if(vs != null) {
         vs.fireEvent(Viewsheet.BIND_ASSEMBLY, getName());
      }
   }

   /**
    * Get the invisible names of the vs assembly actions.
    * @return the invisible action names of a vs assembly.
    */
   private String getActionNamesString() {
      if(actionNames.isEmpty()) {
         return null;
      }

      StringBuilder actions = new StringBuilder();

      for(String action : actionNames) {
         if(actions.length() > 0) {
            actions.append("^");
         }

         actions.append(action);
      }

      return actions.toString();
   }

   /**
    * Gets invisible actions names
    * @return action names
    */
   public Set<String> getActionNames() {
      return actionNames;
   }

   /**
    * Get the visibility of the specific action.
    * @param actionName the name of the specific action.
    * @return <tt>false</tt> if invisible, <tt>true</tt> otherwise.
    */
   public boolean isActionVisible(String actionName) {
      return actionName != null && actionName.length() > 0 &&
         !actionNames.contains(actionName);
   }

   /**
    * Set the visibility of a specific action.
    * @param actionName the name of the specific action.
    * @param visible <tt>false</tt> if invisible, <tt>true</tt> otherwise.
    */
   public void setActionVisible(String actionName, boolean visible) {
      if(actionName != null && actionName.length() > 0) {
         if(visible) {
            actionNames.remove(actionName);
         }
         else {
            actionNames.add(actionName);
         }

         actionNames.remove("D_" + actionName);
      }
   }

   /**
    * Reset runtime values.
    */
   public void resetRuntimeValues() {
      enabledValue.setRValue(null);
      visibleValue.setRValue(null);
      linkValue.setRValue(null);
      fmtInfo.resetRuntimeValues();
   }

   /**
    * Clear all action visibility setting.
    */
   public void resetActionVisible() {
      this.actionNames.clear();
   }

   /**
    * Is the visible control by script.
    */
   public boolean isControlByScript() {
      return controlByScript;
   }

   /**
    * Set the visible is control by script.
    */
   public void setControlByScript(boolean control) {
      this.controlByScript = control;
   }

   /**
    * Check if the pixel position was set by a script (e.g. {@code Assembly.position = [x, y]}).
    * This is a runtime-only flag and is not written to XML. It is not cleared by
    * {@link #resetRuntimeValues()}, because the script-set pixel offset persists across
    * refreshes (and onInit only runs once).
    */
   public boolean isPositionByScript() {
      return positionByScript;
   }

   /**
    * Set whether the pixel position was set by a script.
    */
   public void setPositionByScript(boolean positionByScript) {
      this.positionByScript = positionByScript;
   }

   /**
    * Parse attribute properly.
    * @param elem the specified xml element.
    * @param prop the old property name.
    * @param def the default value.
    */
   protected String getAttributeStr(Element elem, String prop, String def) {
      return VSUtil.getAttributeStr(elem, prop, def);
   }

   /**
    * Parse contents properly.
    * @param elem the specified xml element.
    * @param prop the old property name.
    * @param def the default value.
    */
   protected String getContentsStr(Element elem, String prop, String def) {
      Element node = Tool.getChildNodeByTagName(elem, prop + "Value");
      node = node == null ? Tool.getChildNodeByTagName(elem, prop) : node;

      return node == null ? def : Tool.getValue(node);
   }

   protected void setCSSDefaults() {
      CSSDictionary cssDictionary = CSSDictionary.getDictionary();
      VSCompositeFormat format = getFormat();

      if(format == null) {
         return;
      }

      VSCSSFormat objCssFmt = format.getCSSFormat();

      if(objCssFmt != null) {
         Dimension size = (Dimension) getPixelSize().clone();

         if(cssDictionary.isWidthDefined(objCssFmt.getCSSParam())) {
            size.width = cssDictionary.getWidth(objCssFmt.getCSSParam());
         }

         if(cssDictionary.isHeightDefined(objCssFmt.getCSSParam())) {
            size.height = cssDictionary.getHeight(objCssFmt.getCSSParam());
         }

         setPixelSize(size);

         if(this instanceof LineVSAssemblyInfo) {
            ((LineVSAssemblyInfo) this).setStartPos(new Point(size.width, size.height));
         }

         if(cssDictionary.isPaddingDefined(objCssFmt.getCSSParam())) {
            setPadding(cssDictionary.getPadding(objCssFmt.getCSSParam()));
         }

         if(this instanceof TitledVSAssemblyInfo) {
            VSCompositeFormat titleFormat = getFormatInfo().getFormat(TITLEPATH);

            if(titleFormat != null) {
               CSSParameter objectCssParam = objCssFmt.getCSSParam();
               CSSParameter titleCssParam = titleFormat.getCSSFormat().getCSSParam();

               // set the default title visibility from css
               if(cssDictionary.isVisibleDefined(objectCssParam, titleCssParam)) {
                  ((TitledVSAssemblyInfo) this).setTitleVisibleValue(
                     cssDictionary.isVisible(objectCssParam, titleCssParam));
               }

               // set default css title height
               if(cssDictionary.isHeightDefined(objectCssParam, titleCssParam)) {
                  ((TitledVSAssemblyInfo) this).setTitleHeightValue(
                     cssDictionary.getHeight(objectCssParam, titleCssParam));
                  // a stylesheet height is the customer's choice, not a default
                  ((TitledVSAssemblyInfo) this).setUserTitleHeight(true);
               }
            }
         }
      }
   }

   /**
    * Updates css values that exist outside of VSCSSFormat
    */
   public void updateCSSValues() {
      if(this instanceof TitledVSAssemblyInfo) {
         VSCompositeFormat titleFormat = getFormatInfo().getFormat(TITLEPATH);

         if(titleFormat != null) {
            VSCSSFormat cssTitleFormat = titleFormat.getCSSFormat();
            CSSParameter[] cssParams = CSSParameter.getAllCSSParams(
               cssTitleFormat.getParentCSSParams(), cssTitleFormat.getCSSParam());
            CSSDictionary cssDictionary = CSSDictionary.getDictionary();

            if(cssDictionary.isPaddingDefined(cssParams)) {
               Insets padding = cssDictionary.getPadding(cssParams);
               ((TitledVSAssemblyInfo) this).setTitlePadding(padding, CompositeValue.Type.CSS);
            }
         }
      }
   }

   /**
    * Get the default font of the tittle.
    * @return
    */
   public void updateTitleDefaultFontSize() {
      if(!(this instanceof TitledVSAssemblyInfo)) {
         return;
      }

      FormatInfo formatInfo = getFormatInfo();

      if(formatInfo == null) {
         return;
      }

      VSCompositeFormat format = formatInfo.getFormat(TITLEPATH);

      if(format == null) {
         return;
      }

      Font fontValue = format.getDefaultFormat().getFontValue();

      if(fontValue == null) {
         return;
      }

      Font titleDefaultFont = getTitleDefaultFont();
      format.getDefaultFormat().setFontValue(
         new StyleFont(fontValue.getFamily(), fontValue.getStyle(), titleDefaultFont.getSize()));
   }

   /**
    * Get the default font of the tittle.
    * @return
    */
   private Font getTitleDefaultFont() {
      return getDefaultFont(Font.BOLD, 11);
   }

   /**
    * Get the default font for viewsheet.
    */
   public static Font getDefaultFont(Font font) {
      return getDefaultFont(font.getStyle(), font.getSize());
   }

   /**
    * Get the default font for viewsheet. The size is the caller's size adjusted by the
    * "viewsheet.font.size" property, which may be absolute ("14") or relative ("+2", "-2").
    *
    * <p>A value that is not a number, and one that adjusts the size down to zero or below, are
    * both reported and ignored in favour of a usable size. This accessor is reached from the
    * default-format construction of every assembly type and every chart descriptor, so throwing
    * from here failed the layout of any viewsheet at all, far from the property that caused it.
    */
   public static Font getDefaultFont(int style, int size) {
      String DEFAULT_FONT = StyleFont.DEFAULT_FONT_FAMILY;
      // don't cache, so change will take effect immediately
      String FONT_SIZE = SreeEnv.getProperty("viewsheet.font.size");

      if(FONT_SIZE != null) {
         try {
            if(FONT_SIZE.startsWith("+")) {
               size += Integer.parseInt(FONT_SIZE.substring(1));
            }
            else if(FONT_SIZE.startsWith("-")) {
               size -= Integer.parseInt(FONT_SIZE.substring(1));
            }
            else {
               size = Integer.parseInt(FONT_SIZE);
            }

            if(size < MIN_FONT_SIZE) {
               // a relative value large enough to cancel out the caller's size is the same
               // operator error as an unparseable one, and a non-positive size fails later,
               // further from the property, if it is allowed through
               warnFontSize(FONT_SIZE,
                            "viewsheet.font.size value \"{}\" reduces the font size to {}, " +
                            "using {}pt", FONT_SIZE, size, MIN_FONT_SIZE);
               size = MIN_FONT_SIZE;
            }
            else {
               forgetFontSizeWarning();
            }
         }
         catch(NumberFormatException ex) {
            warnFontSize(FONT_SIZE,
                         "Invalid viewsheet.font.size value \"{}\", leaving the requested " +
                         "size of {}pt unadjusted", FONT_SIZE, size);
         }
      }
      else {
         forgetFontSizeWarning();
      }

      return new StyleFont(DEFAULT_FONT, style, size);
   }

   /**
    * Report a viewsheet.font.size value that is not being used as configured, but only when it
    * differs from the value most recently reported for the current organization.
    * getDefaultFont() is called upwards of thirty times per sheet -- once per assembly default
    * format and once per chart descriptor -- so an unconditional warning would repeat for every
    * object on every viewsheet opened.
    *
    * <p>The suppression is per organization because the property is: SreeEnv resolves it through
    * an inetsoft.org.&lt;orgid&gt;. override when one exists, and every organization's viewsheets
    * are laid out in the same server. A single global key would let the first organization to
    * report a value silence every other organization that happens to have configured the same
    * one -- the empty string and "12pt" being exactly the values several would share.
    *
    * @param fontSize the raw property value, used to suppress a repeat of the same complaint.
    */
   private static void warnFontSize(String fontSize, String format, Object... args) {
      if(!Objects.equals(lastWarnedFontSize.put(warningOrgId(), fontSize), fontSize)) {
         LOG.warn(format, args);
      }
   }

   /**
    * Drop the current organization's suppression state once the property is honoured again --
    * including when it is removed altogether -- so that a value which is corrected and later
    * reintroduced is reported a second time rather than applied in silence. This runs on every
    * default format built; removing an absent key is a lookup that touches no lock.
    */
   private static void forgetFontSizeWarning() {
      lastWarnedFontSize.remove(warningOrgId());
   }

   /**
    * The organization the warning state is keyed on. Only ever a suppression key, so a context
    * that cannot produce one must not fail the font lookup that asked for it -- the whole point
    * of routing this property through an accessor is that getDefaultFont() cannot throw.
    */
   private static String warningOrgId() {
      try {
         String orgId = OrganizationManager.getInstance().getCurrentOrgID();
         return orgId == null ? "" : orgId;
      }
      catch(Exception ex) {
         return "";
      }
   }

   /**
    * Whether the assembly is scaled.
    * @return <tt>true</tt> if scaled, <tt>false</tt> otherwise.
    */
   public boolean isScaled() {
      return this.scaledPosition != null;
   }

   /**
    * Title table data path.
    */
   public static final TableDataPath TITLEPATH = new TableDataPath(-1, TableDataPath.TITLE);
   public static final TableDataPath OBJECTPATH = new TableDataPath(-1, TableDataPath.OBJECT);
   public static final TableDataPath SHEETPATH = new TableDataPath(-1, TableDataPath.SHEET);

   /**
    * Default border color for all VS components.
    */
   public static final Color DEFAULT_BORDER_COLOR = new Color(0xDADADA);
   public static final String DEFAULT_TITLE_BG = "0xf5f5f5";

   private String cls;
   private DynamicValue enabledValue;
   private DynamicValue visibleValue;
   private DynamicValue layoutVisibleValue;
   private String desc;
   private FormatInfo fmtInfo;
   private ClazzHolder<Hyperlink> linkValue = new ClazzHolder<>();
   private Hyperlink.Ref ref;
   private String aname;
   private Point pixelpos; // pixel position
   private Point layoutPosition; // pixel position for vslayout
   private Dimension layoutSize; // pixel size for vslayout
   private Point scaledPosition;
   private Dimension scaledSize;
   protected transient Viewsheet vs;
   private int zIndex;
   private String script;
   private boolean scriptEnabled = true;
   private boolean wizardTemporary = false;
   private boolean wizardEditing = false;
   private ObjectOpenHashSet<String> actionNames = new ObjectOpenHashSet<>(0);
   private boolean controlByScript = false; // visible is control by script
   private boolean positionByScript = false; // pixel position is set by script
   private Insets padding = new Insets(0, 0, 0, 0);
   // whether the author set the padding. Distinguishes a deliberate inset from the creation
   // default, so the seed substitutes for the latter only. Lives here rather than on the chart,
   // which owned it first, because the field it guards has always lived here
   private boolean userPadding = false;
   // whether the author set the size; the density size rules leave such a box alone
   private boolean userSize = false;
   private VizMark vizMark;

   /**
    * The smallest font size viewsheet.font.size may produce. A relative adjustment can take
    * the caller's size to zero or below, which is not a font any renderer can use.
    */
   private static final int MIN_FONT_SIZE = 1;
   // the viewsheet.font.size value most recently complained about, per organization, since the
   // property itself is organization-scoped; see warnFontSize
   private static final Map<String, String> lastWarnedFontSize = new ConcurrentHashMap<>();
   private static final Logger LOG = LoggerFactory.getLogger(VSAssemblyInfo.class);
}
