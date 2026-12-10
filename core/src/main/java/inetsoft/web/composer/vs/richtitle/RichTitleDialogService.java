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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.security.Principal;

/**
 * Opens a chart's title in the rich title dialog and resolves the dialog's drafts.
 */
@Service
@ClusterProxy
public class RichTitleDialogService {
   public RichTitleDialogService(ViewsheetService viewsheetService) {
      this.viewsheetService = viewsheetService;
   }

   /**
    * @return the stored rich title, else the plain title converted, or null unless the assembly
    *         is a marked chart.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public RichTitleDialogModel getModel(@ClusterProxyKey String runtimeId, String objectId,
                                        Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      ChartVSAssemblyInfo info = getMarkedChart(rvs, objectId);

      if(info == null) {
         return null;
      }

      RichTitle rich = info.getRichTitle();

      if(rich != null) {
         RichTitle copy = rich.clone();
         copy.repairRunIds();
         return new RichTitleDialogModel(RichTitleDrafts.fromRichTitle(copy), true);
      }

      return new RichTitleDialogModel(RichTitleDrafts.fromPlain(info.getTitleValue()), false);
   }

   /**
    * Resolves a draft on a copy of the chart, as the chart would draw it.
    * @return the preview, or null unless the assembly is a marked chart.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public RichTitlePreviewModel preview(@ClusterProxyKey String runtimeId, String objectId,
                                        RichTitlePreviewRequest request, Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      ChartVSAssemblyInfo info = getMarkedChart(rvs, objectId);

      if(info == null) {
         return null;
      }

      ChartVSAssemblyInfo copy = (ChartVSAssemblyInfo) info.clone();
      RichTitle rich = RichTitleDrafts.toRichTitle(request == null ? null : request.getDraft());
      copy.setRichTitle(rich);
      applyOverrides(copy, request);
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);

      if(box != null) {
         try {
            box.executeDynamicValues(objectId, rich.getDynamicValues());
         }
         catch(Exception ex) {
            // a failed expression leaves its run's value null
            LOG.debug("Failed to evaluate the rich title draft of {}", objectId, ex);
         }
      }

      ResolvedRichTitle resolved = copy.resolveRichTitle();
      Insets insets = copy.getRichTitleInsets();
      VSCompositeFormat titleFormat =
         copy.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false);
      Color background = titleFormat == null ? null : titleFormat.getBackground();
      boolean userHeight = copy.isUserTitleHeight();

      RichTitlePreviewModel model = new RichTitlePreviewModel();
      model.setTitle(resolved);
      model.setLaneWidth(copy.getRichTitleLaneWidth(copy.getPixelSize().width));
      model.setLaneHeight(resolved.getLaneHeight());
      model.setBackground(background == null ? null : RunColor.fixed(background).toAttribute());
      model.setSetHeight(userHeight ? copy.getTitleHeightValue() : 0);
      model.setTooTall(userHeight && resolved.getContentHeight() + insets.top + insets.bottom >
         copy.getTitleHeightValue());
      model.setSample(RichTitleSample.isCut(box, objectId));
      model.setPlainValue(RichTitleText.plainValue(rich, titleFormat));
      model.setFlatText(RichTitleText.flatten(rich, titleFormat));
      return model;
   }

   /**
    * Puts the unsaved settings of the chart property dialog in place of the stored ones.
    */
   private static void applyOverrides(ChartVSAssemblyInfo copy, RichTitlePreviewRequest request) {
      if(request == null) {
         return;
      }

      if(request.getWidth() != null) {
         copy.setPixelSize(new Dimension(request.getWidth(), copy.getPixelSize().height));
      }

      RichTitleDraft.Padding padding = request.getPadding();

      if(padding != null) {
         copy.setPadding(new Insets(padding.getTop(), padding.getLeft(), padding.getBottom(),
                                    padding.getRight()));
      }

      if(request.getUserTitleHeight() != null) {
         copy.setUserTitleHeight(request.getUserTitleHeight());
      }

      if(request.getTitleHeight() != null) {
         copy.setTitleHeightValue(request.getTitleHeight());
      }
   }

   /**
    * @return the chart's info, or null when the assembly is missing, not a chart or not marked.
    */
   private static ChartVSAssemblyInfo getMarkedChart(RuntimeViewsheet rvs, String objectId) {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      Assembly assembly = vs == null || objectId == null ? null : vs.getAssembly(objectId);

      if(!(assembly instanceof ChartVSAssembly)) {
         return null;
      }

      ChartVSAssemblyInfo info =
         (ChartVSAssemblyInfo) ((ChartVSAssembly) assembly).getVSAssemblyInfo();
      return VizContext.of(info).modern ? info : null;
   }

   private final ViewsheetService viewsheetService;
   private static final Logger LOG = LoggerFactory.getLogger(RichTitleDialogService.class);
}
