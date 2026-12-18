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
package inetsoft.web.graph.model.dialog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import inetsoft.graph.GraphConstants;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.util.Tool;
import inetsoft.web.composer.model.vs.PaddingPaneModel;

import java.awt.*;
import java.io.Serializable;
import java.util.List;
import java.util.*;

@JsonIgnoreProperties(ignoreUnknown = true)
public class LegendFormatDialogModel implements Serializable {
   public LegendFormatDialogModel() {
   }

   static Boolean gapFollowsDefault(LegendsDescriptor legendsDesc, VizContext ctx) {
      return ctx.modern ? !legendsDesc.hasGapUserValue() : null;
   }

   /**
    * The legend padding the chart draws, with no padding shown as the engine's built-in values.
    */
   static Insets shownPadding(LegendsDescriptor legendsDesc, VizContext ctx) {
      Insets padding = VSChartChromeDefaults.resolveLegendPadding(
         legendsDesc.getPadding(), legendsDesc.hasPaddingValue(), ctx);
      return padding != null ? padding : builtInPadding();
   }

   static PaddingPaneModel paddingPane(LegendsDescriptor legendsDesc, VizContext ctx) {
      Insets shown = shownPadding(legendsDesc, ctx);
      PaddingPaneModel pane = new PaddingPaneModel();
      pane.setTop(shown.top);
      pane.setLeft(shown.left);
      pane.setBottom(shown.bottom);
      pane.setRight(shown.right);
      pane.setFollowsDefault(ctx.modern ? !legendsDesc.hasPaddingUserValue() : null);
      return pane;
   }

   // the item insets Legend and LegendItem use when a legend has no padding
   private static Insets builtInPadding() {
      return new Insets(0, 4, 1, 4);
   }

   // an unset alignment reads as Center for a top or bottom row, which the layout centers, and as
   // Start for a left or right column, which the layout stacks from the top
   private static String alignmentName(int alignment, int layout) {
      switch(alignment) {
      case GraphConstants.LEFT_ALIGNMENT:
         return "Start";
      case GraphConstants.RIGHT_ALIGNMENT:
         return "End";
      case GraphConstants.CENTER_ALIGNMENT:
         return "Center";
      default:
         return layout == GraphConstants.LEFT || layout == GraphConstants.RIGHT ?
            "Start" : "Center";
      }
   }

   private static int alignmentValue(String name) {
      switch(name) {
      case "Start":
         return GraphConstants.LEFT_ALIGNMENT;
      case "End":
         return GraphConstants.RIGHT_ALIGNMENT;
      default:
         return GraphConstants.CENTER_ALIGNMENT;
      }
   }

   // only rect-based legends (Color/Size/Texture) actually render the rounded swatch;
   // Shape and Line legends draw glyphs/lines so the toggle is hidden there.
   // Measure-bound color legends paint a gradient band, so the toggle is also hidden.
   // The rounded swatch is a modern-chart look only; a classic chart always draws square
   // swatches, so the toggle would have no effect and is hidden.
   public static boolean isSymbolShapeVisible(String aestheticType, boolean dimension,
                                              VizContext ctx)
   {
      return ctx.modern &&
         (("Color".equals(aestheticType) && dimension) ||
          "Size".equals(aestheticType) ||
          "Texture".equals(aestheticType));
   }

   // only a modern dimension-bound color legend draws the dot swatch
   public static boolean isSymbolDotVisible(String aestheticType, boolean dimension,
                                            VizContext ctx)
   {
      return ctx.modern && "Color".equals(aestheticType) && dimension;
   }

   public LegendFormatDialogModel(ChartInfo info, LegendsDescriptor legendsDesc,
      LegendDescriptor legendDesc, ChartArea area, List<String> targetFields,
      String aestheticType, String field, String titleName, boolean dimension, boolean time,
      boolean node, VizContext ctx)
   {
      // Create LegendFormatGeneralPaneModel.
      generalPaneModel = new LegendFormatGeneralPaneModel();
      final String title = legendDesc.getTitle();
      final String titleValue = legendDesc.getTitleValue();
      generalPaneModel.setTitle(title != null && !"".equals(title) ? title : titleName);
      generalPaneModel.setTitleValue(titleValue != null && !"".equals(titleValue) ?
         titleValue : titleName);
      generalPaneModel.setVisible(legendDesc.isTitleVisible());
      generalPaneModel.setStyle(legendsDesc.getBorder());
      generalPaneModel.setNotShowNull(legendDesc.isNotShowNull());
      generalPaneModel.setNotShowNullVisible(dimension && field != null);
      generalPaneModel.setSymbolSize(legendDesc.getSymbolSize());
      generalPaneModel.setGap(VSChartChromeDefaults.resolveLegendGap(
         legendsDesc.getGap(), legendsDesc.hasGapValue(), ctx, legendsDesc.getLayout()));
      generalPaneModel.setGapFollowsDefault(gapFollowsDefault(legendsDesc, ctx));
      generalPaneModel.setPadding(paddingPane(legendsDesc, ctx));
      generalPaneModel.setRoundCorners(legendsDesc.isRoundCorners());
      generalPaneModel.setSymbolRoundCorners(legendDesc.isSymbolRoundCorners());
      generalPaneModel.setSymbolRoundCornersVisible(
         isSymbolShapeVisible(aestheticType, dimension, ctx));
      generalPaneModel.setSymbolDot(legendDesc.isSymbolDot());
      generalPaneModel.setSymbolDotVisible(isSymbolDotVisible(aestheticType, dimension, ctx));

      if(legendsDesc.getBorderColor() != null) {
         generalPaneModel.setFillColor(
            "#" + Tool.colorToHTMLString(
               VSChartChromeDefaults.resolveLegendBorderColor(legendsDesc.getBorderColor(), ctx)));
      }

      if(legendsDesc.getLayout() >= 1) {
         generalPaneModel.setPosition(LEGEND_POSITIONS[legendsDesc.getLayout() - 1]);
      }

      generalPaneModel.setAlignment(
         alignmentName(legendsDesc.getAlignment(), legendsDesc.getLayout()));

      // Create LegendScalePaneModel.
      scalePaneModel = new LegendScalePaneModel();
      scalePaneModel.setLogarithmic(legendDesc.isLogarithmicScale());
      scalePaneModel.setReverse(legendDesc.isReversed());
      scalePaneModel.setReverseVisible(!"Size".equals(aestheticType) ||
         !GraphTypes.isTreemap(info.getChartType()));
      scalePaneModel.setIncludeZero(legendDesc.isIncludeZero());
      scalePaneModel.setIncludeZeroVisible("Size".equals(aestheticType) &&
         !GraphTypes.isTreemap(info.getChartType()));

      // Create AliasPaneModel.
      aliasPaneModel = new AliasPaneModel();
      Map<String, String> legendItems = GraphUtil.getLegendItems(aestheticType,
         field, targetFields, area);
      Iterator<String> it = legendItems.keySet().iterator();
      List<ModelAlias> aliasList = new ArrayList<>();

      while (it.hasNext()) {
         String item = it.next();
         String alias = legendDesc.getLabelAlias((String) item);
         String text = legendItems.get(item);

         if(alias == null) {
            alias = text;
         }

         aliasList.add(new ModelAlias(text, item, alias));
      }

      aliasList.sort(Comparator.comparing(ModelAlias::getValue));

      aliasPaneModel.setAliasList(aliasList.toArray(new ModelAlias[0]));
      this.dimension = dimension;
      this.time = time;
      this.node = node;
   }

   public void updateLegendFormatDialogModel(ChartInfo cinfo, LegendsDescriptor legendsDesc,
                                             LegendDescriptor legendDesc, String titleName,
                                             VizContext ctx)
   {
      final String title = generalPaneModel.getTitleValue();
      final boolean wasTitleVisible = legendDesc.isTitleVisible();

      if(title == null) {
         legendDesc.setTitleValue("");
      }
      else if(legendDesc.getTitleValue() != null || !Tool.equals(titleName, title)) {
         // re-applying the same text is not an edit
         if(Tool.equals(legendDesc.getTitleValue(), title)) {
            legendDesc.setTitleValue(title);
         }
         else {
            legendDesc.setAuthorTitleValue(title);
         }
      }

      if(generalPaneModel.isVisible() != wasTitleVisible) {
         legendDesc.setAuthorTitleVisible(generalPaneModel.isVisible());
      }

      legendsDesc.setBorder(generalPaneModel.getStyle(), false);
      Color color = Tool.getColorFromHexString(generalPaneModel.getFillColor());

      if(!Tool.equals(color, VSChartChromeDefaults.resolveLegendBorderColor(legendsDesc.getBorderColor(), ctx))) {
         legendsDesc.setBorderColor(color, false);
      }
      final String position = generalPaneModel.getPosition();

      if(position != null) {
         final int layout = getIndexByName(LEGEND_POSITIONS, position) + 1;

         if(layout != legendsDesc.getLayout()) {
            legendsDesc.setAuthorLayout(layout);
         }
      }

      final String alignment = generalPaneModel.getAlignment();

      if(alignment != null) {
         // what the dialog shows for the stored value at the position now chosen; a choice that
         // differs is the author's, e.g. Center kept while moving a row to the side
         final int shown = alignmentValue(
            alignmentName(legendsDesc.getAlignment(), legendsDesc.getLayout()));
         final int chosen = alignmentValue(alignment);

         if(chosen != shown) {
            legendsDesc.setAlignment(chosen);
         }
      }

      legendDesc.setNotShowNull(generalPaneModel.isNotShowNull());
      legendDesc.setSymbolSize(generalPaneModel.getSymbolSize());

      Boolean gapFollowsDefault = generalPaneModel.getGapFollowsDefault();

      if(gapFollowsDefault == null) {
         // no checkbox was shown, so this chart is not modern and the gap is not being resolved;
         // store only a real edit, exactly as this pane behaved before the option existed
         if(generalPaneModel.getGap() !=
            VSChartChromeDefaults.resolveLegendGap(
               legendsDesc.getGap(), legendsDesc.hasGapValue(), ctx,
               legendsDesc.getLayout()))
         {
            legendsDesc.setGap(generalPaneModel.getGap());
         }
      }
      else if(gapFollowsDefault) {
         // clear the author's tier rather than pin a 0 there: a 0 would shadow a stylesheet's
         // legend_gap for good, where clearing hands the gap back to it, or to the unset default
         // that the resolver substitutes for
         legendsDesc.resetGap(CompositeValue.Type.USER);
      }
      else {
         legendsDesc.setGap(generalPaneModel.getGap());
      }

      updatePadding(legendsDesc, ctx);
      legendsDesc.setRoundCorners(generalPaneModel.isRoundCorners());
      legendDesc.setSymbolRoundCorners(generalPaneModel.isSymbolRoundCorners());
      legendDesc.setSymbolDot(generalPaneModel.isSymbolDot());

      legendDesc.setReversed(scalePaneModel.isReverse());
      legendDesc.setLogarithmicScale(scalePaneModel.isLogarithmic());
      legendDesc.setIncludeZero(scalePaneModel.isIncludeZero());

      updateAlias(legendDesc);

      // keep the alias in sync. see GraphUtil.syncLabelAliases(). (60099)
      if(cinfo.getColorField() == null && cinfo.getShapeField() == null) {
         if(legendDesc == legendsDesc.getColorLegendDescriptor()) {
            updateAlias(legendsDesc.getShapeLegendDescriptor());
         }
         else if(legendDesc == legendsDesc.getShapeLegendDescriptor()) {
            updateAlias(legendsDesc.getColorLegendDescriptor());
         }
      }
   }

   private void updatePadding(LegendsDescriptor legendsDesc, VizContext ctx) {
      PaddingPaneModel pane = generalPaneModel.getPadding();

      // a client without the field has nothing to say about the padding
      if(pane == null) {
         return;
      }

      Insets typed = new Insets(pane.getTop(), pane.getLeft(), pane.getBottom(), pane.getRight());
      Boolean followsDefault = pane.getFollowsDefault();

      if(followsDefault == null) {
         // unmarked: store only a real edit, so OK alone keeps the built-in insets
         if(!typed.equals(shownPadding(legendsDesc, ctx))) {
            legendsDesc.setPadding(typed);
         }
      }
      else if(followsDefault) {
         // clear the author's tier so a stylesheet's padding, or the density's, applies again
         legendsDesc.resetPadding(CompositeValue.Type.USER);
      }
      else {
         legendsDesc.setPadding(typed);
      }
   }

   private void updateAlias(LegendDescriptor legendDesc) {
      ModelAlias[] list = aliasPaneModel.getAliasList();

      for(ModelAlias item : list) {
         String alias = item.getAlias().trim();
         String label = item.getLabel();
         String value = item.getValue();
         legendDesc.setLabelAlias(value, ("".equals(alias) || alias.equals(label)) ? null : alias);
      }
   }

   /**
    * Gets array index by item name.
    *
    * @param arr  array name.
    * @param name element content of the string type array.
    *
    * @return the index which responded to the name in array.
    */
   private int getIndexByName(String[] arr, String name) {
      int index = 0;

      for(int i = 0; i < arr.length; i++) {
         if(name.equals(arr[i])) {
            index = i;
         }
      }

      return index;
   }

   public AliasPaneModel getAliasPaneModel() {
      return aliasPaneModel;
   }

   public void setAliasPaneModel(AliasPaneModel aliasPaneModel) {
      this.aliasPaneModel = aliasPaneModel;
   }

   public LegendFormatGeneralPaneModel getLegendFormatGeneralPaneModel() {
      return generalPaneModel;
   }

   public void setLegendFormatGeneralPaneModel(
      LegendFormatGeneralPaneModel generalPaneModel)
   {
      this.generalPaneModel = generalPaneModel;
   }

   public LegendScalePaneModel getLegendScalePaneModel() {
      return scalePaneModel;
   }

   public void setLegendScalePaneModel(LegendScalePaneModel scalePaneModel) {
      this.scalePaneModel = scalePaneModel;
   }

   public void setDimension(boolean dimension) {
      this.dimension = dimension;
   }

   public boolean isDimension() {
      return this.dimension;
   }

   public boolean isTime() {
      return time;
   }

   public void setTime(boolean time) {
      this.time = time;
   }

   public boolean isNode() {
      return node;
   }

   public void setNode(boolean node) {
      this.node = node;
   }

   private AliasPaneModel aliasPaneModel;
   private LegendFormatGeneralPaneModel generalPaneModel;
   private LegendScalePaneModel scalePaneModel;
   private boolean dimension;
   private boolean time;
   private boolean node;

   private static final String[] LEGEND_POSITIONS = {"Top", "Right", "Bottom", "Left", "In Place"};
}
