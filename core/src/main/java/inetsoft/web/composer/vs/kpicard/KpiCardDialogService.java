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
package inetsoft.web.composer.vs.kpicard;

import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRun;
import inetsoft.util.CancelledException;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.composer.model.vs.SizePositionPaneModel;
import inetsoft.web.composer.vs.dialog.TextPropertyDialogService;
import inetsoft.web.composer.vs.objects.controller.KpiCardService;
import inetsoft.web.composer.vs.richtitle.*;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.model.VSTextModel;
import inetsoft.web.viewsheet.service.VSDialogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.Insets;
import java.security.Principal;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Draws a card with the settings of the open dialog. All of it happens on a copy, so the
 * dashboard doesn't change.
 */
@Service
@ClusterProxy
public class KpiCardDialogService {
   public KpiCardDialogService(ViewsheetService viewsheetService, VSDialogService dialogService,
                               QueryManagerService queryManagerService,
                               RichTitleDialogService titleService)
   {
      this.viewsheetService = viewsheetService;
      this.dialogService = dialogService;
      this.queryManagerService = queryManagerService;
      this.titleService = titleService;
   }

   /**
    * @return the card as the viewer would draw it after OK, or null if the object is no card.
    * @throws CancelledException if a newer request cancelled the read of the data.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public KpiCardPreviewModel preview(@ClusterProxyKey String runtimeId, String objectId,
                                      KpiCardPreviewRequest request, Principal principal)
      throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(runtimeId, principal, () -> {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
         Draft draft = prepare(rvs, objectId, request, principal);

         if(draft == null) {
            return null;
         }

         TextVSAssemblyInfo info = draft.info();
         KpiCardData data = info.getCardData();
         KpiCardPreviewModel model =
            new KpiCardPreviewModel(info.getCardSize(), new VSTextModel(draft.card(), rvs));
         model.setError(data.error() != null ? data.error() :
                           firstFailure(draft, principal));
         model.setMoreRows(data.moreRows());
         model.setBackdrop(backdrop(rvs.getViewsheet()));
         return model;
      });
   }

   /**
    * @return the draft of Advanced on the card with the form's settings, or null if the object is
    *         no card that is drawn.
    * @throws CancelledException if a newer request cancelled the read of the data.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public RichTitlePreviewModel previewAdvanced(@ClusterProxyKey String runtimeId, String objectId,
                                                KpiCardPreviewRequest request,
                                                Principal principal) throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(runtimeId, principal, () -> {
         Draft draft = prepare(viewsheetService.getViewsheet(runtimeId, principal), objectId,
                               request, principal);
         return draft == null || !draft.info().isRichTitleActive() ? null :
            titleService.previewCard(draft.info(), draft.failures());
      });
   }

   // as the browser fills the dashboard
   private static String backdrop(Viewsheet vs) {
      String color = VSCSSUtil.getBackgroundRGBA(
         vs.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH));
      return color.isEmpty() ? Tool.getVSCSSBgColorHexString() : color;
   }

   // in the order of OK, so that the size is the same
   private Draft prepare(RuntimeViewsheet rvs, String objectId, KpiCardPreviewRequest request,
                         Principal principal) throws Exception
   {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();

      if(vs == null || !(vs.getAssembly(objectId) instanceof TextVSAssembly stored)) {
         return null;
      }

      TextVSAssemblyInfo before = KpiCardService.beforeEdit(stored);

      if(before == null) {
         return null;
      }

      TextVSAssembly card = (TextVSAssembly) stored.clone();
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      RichTitleDraft.Padding padding = request.padding();

      if(padding != null) {
         info.setPadding(new Insets(padding.getTop(), padding.getLeft(), padding.getBottom(),
                                    padding.getRight()));
      }

      if(request.width() != null && request.height() != null) {
         SizePositionPaneModel size = new SizePositionPaneModel();
         size.setWidth(request.width());
         size.setHeight(request.height());
         size.setSizeFollowsDensity(request.followContent());
         dialogService.setAssemblySizeFollowingDensity(info, size, vs);
      }

      if(request.data() != null) {
         TextPropertyDialogService.checkReadPermission(
            queryManagerService, info, request.data(), request.pane(), principal);
         info.setScalarBindingInfo(TextPropertyDialogService.toBinding(request.data()));
      }

      KpiCardForm.apply(request.pane(), info);

      if(request.draft() != null) {
         info.setRichTitle(RichTitleDrafts.toRichTitle(request.draft()));
         KpiCardLayouts.readBack(info.getKpiCard(), info.getRichTitle());
      }

      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);
      info.setCardData(box == null ? KpiCardData.EMPTY : KpiCardDraftReader.read(box, card));
      Map<DynamicValue, String> failures = new IdentityHashMap<>();

      if(box != null) {
         run(box, card, failures);
         box.matchRichTitle(card, info.getRichTitle());
      }

      KpiCardService.afterEdit(card, before);
      return new Draft(card, info, failures);
   }

   // a value that fails costs only its own piece; its message is shown
   private static void run(ViewsheetSandbox box, TextVSAssembly card,
                           Map<DynamicValue, String> failures)
   {
      for(DynamicValue value : KpiCardDraftReader.values(card)) {
         try {
            KpiCardDraftReader.execute(box, card, value);
         }
         catch(CancelledException ex) {
            throw ex;
         }
         catch(Exception ex) {
            LOG.debug("Failed to evaluate an expression of the edited card {}",
                      card.getAbsoluteName(), ex);
            String message = RichTitleEvaluation.scriptMessage(ex);
            failures.put(value, message == null ? "" : message);
         }
      }
   }

   // the message of the first value that failed, with the name of its field or piece
   private static String firstFailure(Draft draft, Principal principal) {
      for(DynamicValue value : KpiCardDraftReader.values(draft.card())) {
         String message = draft.failures().get(value);

         if(message != null) {
            String name = nameOf(draft.info(), value, Catalog.getCatalog(principal));
            return name == null ? message : name + ": " + message;
         }
      }

      return null;
   }

   private static String nameOf(TextVSAssemblyInfo info, DynamicValue value, Catalog catalog) {
      if(value == info.getKpiCard().getTarget()) {
         return catalog.getString(PIECE + KpiCardNames.TARGET_RUN);
      }

      if(value == info.getKpiCard().getDate()) {
         return catalog.getString("Date");
      }

      for(TitleRun run : info.getRichTitle().getRuns()) {
         if(run.getDynamicValues().stream().anyMatch(own -> own == value)) {
            // the form's own pieces have a name in the author's language
            String key = PIECE + run.getId();
            String name = catalog.getString(key);
            return key.equals(name) ? run.getName() : name;
         }
      }

      return null;
   }

   private record Draft(TextVSAssembly card, TextVSAssemblyInfo info,
                        Map<DynamicValue, String> failures)
   {
   }

   private static final String PIECE = "composer.vs.kpiCard.piece.";
   private final ViewsheetService viewsheetService;
   private final VSDialogService dialogService;
   private final QueryManagerService queryManagerService;
   private final RichTitleDialogService titleService;
   private static final Logger LOG = LoggerFactory.getLogger(KpiCardDialogService.class);
}
