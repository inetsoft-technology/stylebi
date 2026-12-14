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
package inetsoft.web.viewsheet.controller;

import inetsoft.web.viewsheet.*;
import inetsoft.web.viewsheet.event.VSClearInteractionEvent;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import java.security.Principal;

@Controller
public class VSClearInteractionController {
   @Autowired
   public VSClearInteractionController(RuntimeViewsheetRef runtimeViewsheetRef,
                                       VSClearInteractionServiceProxy clearInteractionService)
   {
      this.runtimeViewsheetRef = runtimeViewsheetRef;
      this.clearInteractionService = clearInteractionService;
   }

   /**
    * Clears a kind of interaction state (the shared drill filter) on every component.
    */
   @Undoable
   @LoadingMask
   @MessageMapping("/vs/clear-interactions")
   @HandleAssetExceptions
   public void eventHandler(@Payload VSClearInteractionEvent event, @LinkUri String linkUri,
                            Principal principal, CommandDispatcher dispatcher)
      throws Exception
   {
      clearInteractionService.eventHandler(runtimeViewsheetRef.getRuntimeId(), event,
                                           linkUri, principal, dispatcher);
   }

   private final RuntimeViewsheetRef runtimeViewsheetRef;
   private final VSClearInteractionServiceProxy clearInteractionService;
}
