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

import inetsoft.util.CancelledException;
import inetsoft.util.Tool;
import inetsoft.web.composer.vs.richtitle.RichTitlePreviewModel;
import inetsoft.web.factory.RemainingPath;
import inetsoft.web.security.RequiresComposerAccess;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.concurrent.Callable;

/**
 * The REST endpoints of a KPI card's form.
 */
@RestController
public class KpiCardDialogController {
   public KpiCardDialogController(KpiCardDialogServiceProxy serviceProxy) {
      this.serviceProxy = serviceProxy;
   }

   /**
    * Makes the present state of the form its new base: before Advanced opens on it, and with the
    * title Advanced was closed with.
    */
   @RequiresComposerAccess
   @PostMapping("/api/composer/vs/kpi-card/title")
   public KpiCardPaneModel getTitle(@RequestBody KpiCardTitleRequest request) {
      return request.pane() == null || request.pane().card() == null ? null :
         KpiCardForm.rebase(request.pane(), request.advanced());
   }

   /**
    * @param runtimeId the encoded runtime id of the viewsheet.
    * @return the card with the form's settings, null if the object is no card, or no content if a
    *         newer preview took its place.
    */
   @RequiresComposerAccess
   @PostMapping("/api/composer/vs/kpi-card/preview/{objectId}/**")
   public ResponseEntity<KpiCardPreviewModel> preview(
      @RequestBody KpiCardPreviewRequest request, @PathVariable("objectId") String objectId,
      @RemainingPath String runtimeId, Principal principal) throws Exception
   {
      return answer(() -> serviceProxy.preview(
         Tool.byteDecode(runtimeId), objectId, request, principal));
   }

   /**
    * @param runtimeId the encoded runtime id of the viewsheet.
    * @return the draft of Advanced, null if the object is no card that is drawn, or no content if
    *         a newer preview took its place.
    */
   @RequiresComposerAccess
   @PostMapping("/api/composer/vs/kpi-card/advanced-preview/{objectId}/**")
   public ResponseEntity<RichTitlePreviewModel> previewAdvanced(
      @RequestBody KpiCardPreviewRequest request, @PathVariable("objectId") String objectId,
      @RemainingPath String runtimeId, Principal principal) throws Exception
   {
      return answer(() -> serviceProxy.previewAdvanced(
         Tool.byteDecode(runtimeId), objectId, request, principal));
   }

   private static <T> ResponseEntity<T> answer(Callable<T> preview) throws Exception {
      try {
         return ResponseEntity.ok(preview.call());
      }
      catch(Exception ex) {
         // wrapped when it comes from another node
         if(ExceptionUtils.indexOfType(ex, CancelledException.class) >= 0) {
            return ResponseEntity.noContent().build();
         }

         throw ex;
      }
   }

   private final KpiCardDialogServiceProxy serviceProxy;
}
