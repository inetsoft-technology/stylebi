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

import inetsoft.util.Tool;
import inetsoft.web.factory.RemainingPath;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

/**
 * The REST endpoints of the rich title dialog.
 */
@RestController
public class RichTitleDialogController {
   public RichTitleDialogController(RichTitleDialogServiceProxy serviceProxy) {
      this.serviceProxy = serviceProxy;
   }

   /**
    * @param runtimeId the encoded runtime id of the viewsheet.
    * @return what the dialog opens on, or null unless the assembly is a marked chart.
    */
   @GetMapping("/api/composer/vs/rich-title/model/{objectId}/**")
   public RichTitleDialogModel getModel(@PathVariable("objectId") String objectId,
                                        @RemainingPath String runtimeId,
                                        Principal principal)
      throws Exception
   {
      return serviceProxy.getModel(Tool.byteDecode(runtimeId), objectId, principal);
   }

   /**
    * @param runtimeId the encoded runtime id of the viewsheet.
    * @return what the dialog opens on for the chart's footer, or null unless the assembly is a
    *         marked chart.
    */
   @GetMapping("/api/composer/vs/rich-title/footer-model/{objectId}/**")
   public RichTitleDialogModel getFooterModel(@PathVariable("objectId") String objectId,
                                              @RemainingPath String runtimeId,
                                              Principal principal)
      throws Exception
   {
      return serviceProxy.getFooterModel(Tool.byteDecode(runtimeId), objectId, principal);
   }

   /**
    * @param runtimeId the encoded runtime id of the viewsheet.
    * @return the resolved draft, or null unless the assembly is a marked chart.
    */
   @PostMapping("/api/composer/vs/rich-title/preview/{objectId}/**")
   public RichTitlePreviewModel preview(@RequestBody RichTitlePreviewRequest request,
                                        @PathVariable("objectId") String objectId,
                                        @RemainingPath String runtimeId,
                                        Principal principal)
      throws Exception
   {
      return serviceProxy.preview(Tool.byteDecode(runtimeId), objectId, request, principal);
   }

   /**
    * @param runtimeId the encoded runtime id of the viewsheet.
    * @return the outputs bound to one aggregate value, empty unless the assembly is a marked chart.
    */
   @GetMapping("/api/composer/vs/rich-title/text-values/{objectId}/**")
   public List<RichTitleTextValue> getTextValues(@PathVariable("objectId") String objectId,
                                                 @RemainingPath String runtimeId,
                                                 Principal principal)
      throws Exception
   {
      return serviceProxy.getTextValues(Tool.byteDecode(runtimeId), objectId, principal);
   }

   /**
    * @param runtimeId the encoded runtime id of the viewsheet.
    * @return what the chart's date comparison offers, or null unless the assembly is a marked chart.
    */
   @GetMapping("/api/composer/vs/rich-title/comparison/{objectId}/**")
   public RichTitleComparisonModel getComparison(@PathVariable("objectId") String objectId,
                                                 @RemainingPath String runtimeId,
                                                 Principal principal)
      throws Exception
   {
      return serviceProxy.getComparison(Tool.byteDecode(runtimeId), objectId, principal);
   }

   /**
    * @return the tone colours for the dialog's swatches.
    */
   @GetMapping("/api/composer/vs/rich-title/tones")
   public List<RichTitleToneModel> getTones() {
      return RichTitleToneModel.all();
   }

   /**
    * @return the icons an icon run can have, in their order, for the dialog's picker.
    */
   @GetMapping("/api/composer/vs/rich-title/icons")
   public List<RichTitleIconModel> getIcons() {
      return RichTitleIconModel.all();
   }

   private final RichTitleDialogServiceProxy serviceProxy;
}
