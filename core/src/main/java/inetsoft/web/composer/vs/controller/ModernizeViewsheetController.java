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
package inetsoft.web.composer.vs.controller;

import inetsoft.web.composer.vs.event.ModernizeViewsheetEvent;
import inetsoft.web.composer.vs.event.SwitchVizMarkEvent;
import inetsoft.web.security.RequiresComposerAccess;
import inetsoft.web.viewsheet.*;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.LinkUri;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import java.security.Principal;

/**
 * Modernize the focused dashboard. One undo step for the whole action - @Undoable snapshots after
 * the action returns, so Ctrl+Z restores the unmarked state and, with it, the offer to modernize.
 */
@Controller
public class ModernizeViewsheetController {
   @Autowired
   public ModernizeViewsheetController(RuntimeViewsheetRef runtimeViewsheetRef,
                                       ModernizeViewsheetServiceProxy modernizeViewsheetService)
   {
      this.runtimeViewsheetRef = runtimeViewsheetRef;
      this.modernizeViewsheetService = modernizeViewsheetService;
   }

   @Undoable
   @LoadingMask
   @HandleAssetExceptions
   @RequiresComposerAccess
   @MessageMapping("composer/viewsheet/modernize")
   public void modernize(@Payload(required = false) ModernizeViewsheetEvent event,
                         Principal principal, CommandDispatcher commandDispatcher,
                         @LinkUri String linkUri)
      throws Exception
   {
      modernizeViewsheetService.modernize(runtimeViewsheetRef.getRuntimeId(),
                                         event == null ? null : event.getDark(), principal,
                                         commandDispatcher, linkUri);
   }

   /**
    * Accept the offer to switch the dashboard's mark. One undo step, like modernize.
    */
   @Undoable
   @LoadingMask
   @HandleAssetExceptions
   @RequiresComposerAccess
   @MessageMapping("composer/viewsheet/switch-mark")
   public void switchMark(@Payload SwitchVizMarkEvent event, Principal principal,
                          CommandDispatcher commandDispatcher, @LinkUri String linkUri)
      throws Exception
   {
      modernizeViewsheetService.switchMark(runtimeViewsheetRef.getRuntimeId(), event.isDark(),
                                          principal, commandDispatcher, linkUri);
   }

   private final RuntimeViewsheetRef runtimeViewsheetRef;
   private final ModernizeViewsheetServiceProxy modernizeViewsheetService;
}
