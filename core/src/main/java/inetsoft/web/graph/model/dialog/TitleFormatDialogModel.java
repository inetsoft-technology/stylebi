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
import inetsoft.uql.CompositeValue;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.uql.viewsheet.graph.TitleDescriptor;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;

import java.io.Serializable;
import java.util.Objects;

@JsonIgnoreProperties(ignoreUnknown = true)
public class TitleFormatDialogModel implements Serializable {
   public TitleFormatDialogModel() {
   }

   static int shownLabelGap(TitleDescriptor titleDesc, VizContext ctx) {
      String title = titleDesc.getTitle();
      boolean customTitle = title != null && !title.isEmpty();
      int source = VSChartChromeDefaults.axisTitleGapSource(
         titleDesc.getLabelGap(), titleDesc.hasLabelGapUserValue(), customTitle, ctx);
      return VSChartChromeDefaults.resolveAxisTitleGap(
         source, titleDesc.hasLabelGapValue(), true, ctx);
   }

   /**
    * Check whether a title is a y or y2 title drawn as a row above the plot of a modern chart,
    * which has no rotation of its own: the row is horizontal whatever rotation is stored.
    * @param axisType the axis of the title, "x", "x2", "y" or "y2", null if not known.
    * @param laneChart true if the chart type is drawn in a rectangular, non-3D coordinate.
    */
   static boolean isLaneAxis(String axisType, boolean laneChart, VizContext ctx) {
      return laneChart && ctx.modern &&
         (ChartArea.Y_TITLE.equals(axisType) || ChartArea.Y2_TITLE.equals(axisType));
   }

   public TitleFormatDialogModel(TitleDescriptor titleDesc, String oldTitle, VizContext ctx) {
      this(titleDesc, oldTitle, ctx, null, false);
   }

   public TitleFormatDialogModel(TitleDescriptor titleDesc, String oldTitle, VizContext ctx,
                                 String axisType, boolean laneChart)
   {
      this.oldTitle = oldTitle;
      String title = titleDesc.getTitle();
      String titleValue = titleDesc.getTitleValue();

      if(title != null && title.isEmpty()) {
         title = null;
      }

      if(titleValue != null && titleValue.isEmpty()) {
         titleValue = null;
      }

      if(title != null) {
         this.oldTitle = title;
      }

      // Create TitleFormatPaneModel.
      titleFormatPaneModel = new TitleFormatPaneModel();
      titleFormatPaneModel.setTitle(titleValue != null && !"".equals(titleValue) ?
         titleValue : this.oldTitle);
      titleFormatPaneModel.setCurrentTitle(this.oldTitle);
      RotationRadioGroupModel rotationModel = new RotationRadioGroupModel();
      Number rotation = titleDesc.getTextFormat().getRotation();
      boolean lane = isLaneAxis(axisType, laneChart, ctx);

      if(lane) {
         // what is stored is not what is drawn
         rotationModel.setRotation("0");
         titleFormatPaneModel.setRotationHidden(true);
      }
      else if(rotation != null) {
         rotationModel.setRotation(rotation.toString());
      }

      titleFormatPaneModel.setRotationRadioGroupModel(rotationModel);
      titleFormatPaneModel.setLabelGap(shownLabelGap(titleDesc, ctx));
      titleFormatPaneModel.setLabelGapFollowsDefault(
         ctx.modern ? !titleDesc.hasLabelGapUserValue() : null);
   }

   public void updateTitleProperties(TitleDescriptor titleDesc, VizContext ctx) {
      updateTitleProperties(titleDesc, ctx, null, false);
   }

   public void updateTitleProperties(TitleDescriptor titleDesc, VizContext ctx, String axisType,
                                     boolean laneChart)
   {
      // taken before the title edit, which changes whether the title is custom
      int shownGap = shownLabelGap(titleDesc, ctx);
      String title = titleFormatPaneModel.getTitle();

      if(!Objects.equals(title, this.oldTitle)) {
         if(titleDesc.getTitleValue() != null &&
            "=".equals(titleDesc.getTitleValue()) || title == null)
         {
            titleDesc.setAuthorTitleValue("");
         }
         else {
            titleDesc.setAuthorTitleValue(title);
         }
      }

      RotationRadioGroupModel rotationModel =
         titleFormatPaneModel.getRotationRadioGroupModel();
      String rotation = rotationModel.getRotation();

      // a row title is never turned, so a rotation sent by a client is not stored
      if(rotation != null && !isLaneAxis(axisType, laneChart, ctx)) {
         titleDesc.getTextFormat().setRotation(Float.parseFloat(rotation));
      }

      Boolean labelGapFollowsDefault = titleFormatPaneModel.getLabelGapFollowsDefault();

      if(labelGapFollowsDefault == null) {
         // no checkbox was shown, so store only a real edit
         if(titleFormatPaneModel.getLabelGap() != shownGap) {
            titleDesc.setLabelGap(titleFormatPaneModel.getLabelGap());
         }
      }
      else if(labelGapFollowsDefault) {
         // clearing the author tier hands the gap back to the stylesheet or the density default
         titleDesc.resetLabelGap(CompositeValue.Type.USER);
      }
      else {
         titleDesc.setLabelGap(titleFormatPaneModel.getLabelGap());
      }
   }

   public TitleFormatPaneModel getTitleFormatPaneModel() {
      return titleFormatPaneModel;
   }

   public void setTitleFormatPaneModel(TitleFormatPaneModel titleFormatPaneModel) {
      this.titleFormatPaneModel = titleFormatPaneModel;
   }

   public String getOldTitle() {
      return oldTitle;
   }

   public void setOldTitle(String title) {
      this.oldTitle = title;
   }

   @Override
   public String toString() {
      return "TitleFormatDialogModel{" +
         "oldTitle='" + oldTitle + '\'' +
         ", titleFormatPaneModel=" + titleFormatPaneModel +
         '}';
   }

   private String oldTitle;
   private TitleFormatPaneModel titleFormatPaneModel;
}
