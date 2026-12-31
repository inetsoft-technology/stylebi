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
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;
import inetsoft.web.composer.model.vs.SizePositionPaneModel;
import inetsoft.web.composer.vs.dialog.TextPropertyDialogService;
import inetsoft.web.composer.vs.objects.controller.KpiCardService;
import inetsoft.web.composer.vs.richtitle.*;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.model.VSTextModel;
import inetsoft.web.viewsheet.service.VSDialogService;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.Insets;
import java.security.Principal;
import java.util.*;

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
         String error = data.error() != null ? dataFailure(draft, principal) :
            firstFailure(draft, principal);
         model.setError(error == null && isTargetMissing(draft) ?
                           Catalog.getCatalog(principal).getString(NO_TARGET) : error);
         model.setMoreRows(data.moreRows());
         model.setLimited(data.limited());
         model.setTrendRoom(trendRoom(info, model.getTitle()));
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
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
         Draft draft = prepare(rvs, objectId, request, principal);

         if(draft == null || !draft.info().isRichTitleActive()) {
            return null;
         }

         RichTitlePreviewModel model = titleService.previewCard(draft.info(), draft.failures());
         model.setSample(draft.info().getCardData().limited() ||
                            rvs.getViewsheet().getViewsheetInfo().isMetadata());
         return model;
      });
   }

   // the layout refuses a trend its row has no room for; the lower edge cuts one
   private static KpiCardPreviewModel.TrendRoom trendRoom(TextVSAssemblyInfo info,
                                                          ResolvedRichTitle title)
   {
      if(title == null) {
         return null;
      }

      if(title.isTrendRefused()) {
         return KpiCardPreviewModel.TrendRoom.WIDTH;
      }

      int bottom = info.getCardBox().content().height;

      for(ResolvedCell cell : title.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               int end = title.getOffsetY() + cell.getY() + line.getTop() + run.getTop() +
                  run.getHeight();

               if("trend".equals(run.getKind()) && end > bottom) {
                  return KpiCardPreviewModel.TrendRoom.HEIGHT;
               }
            }
         }
      }

      return null;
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

      TextPropertyDialogService.checkReadPermission(
         queryManagerService, info, request.data(), request.pane(), principal);

      if(request.data() != null) {
         info.setScalarBindingInfo(TextPropertyDialogService.toBinding(request.data()));
      }

      KpiCardForm.apply(request.pane(), info);

      if(request.draft() != null) {
         info.setRichTitle(RichTitleDrafts.toRichTitle(request.draft()));
         KpiCardLayouts.readBack(info.getKpiCard(), info.getRichTitle());
      }

      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);
      Map<DynamicValue, String> failures = new IdentityHashMap<>();

      if(box != null) {
         read(box, card);
         run(box, card, failures);
         box.matchRichTitle(card, info.getRichTitle());
      }

      KpiCardService.afterEdit(card, before);
      return new Draft(box, card, info, failures);
   }

   // a failure is in the data that is read
   private static void read(ViewsheetSandbox box, TextVSAssembly card) throws Exception {
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      KpiCardData data = box.readCard(card);
      info.setCardData(data);

      // these can use the numbers of the card, which were still those of the open one
      if(!isValueFailed(data) && info.getKpiCard().getDataValues().stream()
         .anyMatch(value -> VSUtil.isScriptValue(value.getDValue())))
      {
         info.setCardData(box.readCard(card));
      }
   }

   // nothing but the message was read, so another read would only fail again
   private static boolean isValueFailed(KpiCardData data) {
      return data.error() != null && data.equals(
         KpiCardData.builder().limited(data.limited()).error(data.error()).build());
   }

   // the message of the value or the aggregate with its name, or null if neither is what failed
   private static String bindingFailure(ViewsheetSandbox box, TextVSAssembly card,
                                        Principal principal) throws Exception
   {
      if(card.getScalarBindingInfo() == null) {
         return null;
      }

      List<DynamicValue> values = card.getScalarBindingInfo().getDynamicValues();
      Map<String, DynamicValue> fields = new LinkedHashMap<>();
      fields.put(PIECE + KpiCardNames.VALUE_RUN, values.get(0));
      fields.put("Aggregate", values.get(values.size() - 1));

      for(Map.Entry<String, DynamicValue> field : fields.entrySet()) {
         try {
            box.executeDynamicValues(card, List.of(field.getValue()));
         }
         catch(Exception ex) {
            rethrowTransient(ex);

            if(isFailure(card, ex)) {
               return named(Catalog.getCatalog(principal).getString(field.getKey()), card, ex);
            }
         }
      }

      return null;
   }

   // a value that fails costs only its own piece; its message is shown
   private static void run(ViewsheetSandbox box, TextVSAssembly card,
                           Map<DynamicValue, String> failures) throws Exception
   {
      RichTitle title = ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).getRichTitle();

      // the target and the date ran with the read
      for(DynamicValue value : title.getDynamicValues()) {
         try {
            box.executeDynamicValues(card, Collections.singletonList(value));
         }
         catch(Exception ex) {
            rethrowTransient(ex);
            LOG.debug("Failed to evaluate an expression of the edited card {}",
                      card.getAbsoluteName(), ex);
            String message = RichTitleEvaluation.scriptMessage(ex);
            failures.put(value, message == null ? "" : message);
         }
      }
   }

   // these say nothing about the draft
   private static void rethrowTransient(Exception ex) throws Exception {
      for(Class<? extends RuntimeException> type : TRANSIENT) {
         RuntimeException found = ExceptionUtils.throwableOfType(ex, type);

         if(found != null) {
            throw found;
         }
      }

      if(ScriptTimeoutGuard.isStop(ex)) {
         throw ex;
      }

      DataUnavailable.rethrow(ex);
      TableLoadException.rethrow(ex);
   }

   // the message of the read, with the name of the field if its expression failed
   private static String dataFailure(Draft draft, Principal principal) throws Exception {
      String unbound = bindingFailure(draft.box(), draft.card(), principal);

      if(unbound != null) {
         return unbound;
      }

      KpiCard card = draft.info().getKpiCard();
      String message = draft.info().getCardData().error();
      boolean dated = card.getComparison() != KpiCard.Comparison.NONE &&
         card.getThisPeriod() == KpiCard.ThisPeriod.DATE;

      for(DynamicValue value : card.getDataValues()) {
         boolean target = value == card.getTarget();

         if(!target && !dated) {
            continue;
         }

         try {
            draft.box().executeDynamicValues(draft.card(), List.of(value));
         }
         catch(Exception ex) {
            rethrowTransient(ex);

            // a target can fail only because there are no numbers
            if(isFailure(draft.card(), ex)) {
               return named(Catalog.getCatalog(principal).getString(
                  target ? PIECE + KpiCardNames.TARGET_RUN : "Date"), draft.card(), ex);
            }
         }
      }

      return message;
   }

   private static String named(String field, TextVSAssembly card, Exception ex) {
      String message = RichTitleEvaluation.scriptMessage(ex);
      return field + ": " + (message == null ? errorOf(card) : message);
   }

   // whether this is what the data of the card tells, perhaps without the name of a class
   private static boolean isFailure(TextVSAssembly card, Exception ex) {
      return ExceptionUtils.getThrowableList(ex).stream()
         .anyMatch(cause -> cause.getMessage() != null &&
            cause.getMessage().endsWith(errorOf(card)));
   }

   private static String errorOf(TextVSAssembly card) {
      return ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).getCardData().error();
   }

   // a target was entered and gave no number; the card only leaves it out
   private static boolean isTargetMissing(Draft draft) {
      KpiCard card = draft.info().getKpiCard();
      KpiCardData data = draft.info().getCardData();
      // an expression can miss the value of a card without rows
      return card.isTargetTyped() && data.target() == null &&
         (data.value() != null || !VSUtil.isScriptValue(card.getTargetValue()));
   }

   // the message of the first piece that failed, with its name
   private static String firstFailure(Draft draft, Principal principal) {
      for(DynamicValue value : draft.info().getRichTitle().getDynamicValues()) {
         String message = draft.failures().get(value);

         if(message != null) {
            String name = nameOf(draft.info(), value, Catalog.getCatalog(principal));
            return name == null ? message : name + ": " + message;
         }
      }

      return null;
   }

   private static String nameOf(TextVSAssemblyInfo info, DynamicValue value, Catalog catalog) {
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

   private record Draft(ViewsheetSandbox box, TextVSAssembly card, TextVSAssemblyInfo info,
                        Map<DynamicValue, String> failures)
   {
   }

   private static final List<Class<? extends RuntimeException>> TRANSIENT =
      List.of(CancelledException.class, ConfirmException.class, LockRestoreException.class);
   private static final String PIECE = "composer.vs.kpiCard.piece.";
   private static final String NO_TARGET = "composer.vs.kpiCard.hint.noTarget";
   private final ViewsheetService viewsheetService;
   private final VSDialogService dialogService;
   private final QueryManagerService queryManagerService;
   private final RichTitleDialogService titleService;
   private static final Logger LOG = LoggerFactory.getLogger(KpiCardDialogService.class);
}
