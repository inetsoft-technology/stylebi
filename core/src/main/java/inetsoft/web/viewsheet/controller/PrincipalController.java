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

import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.viewsheet.SheetExtensionSupport;
import inetsoft.web.admin.presentation.AISettingsService;
import inetsoft.web.viewsheet.command.SetPrincipalCommand;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.security.Principal;
import java.util.List;

@Controller
public class PrincipalController {
   @Autowired
   public PrincipalController(SecurityEngine securityEngine, AISettingsService aiSettingsService) {
      this.securityEngine = securityEngine;
      this.aiSettingsService = aiSettingsService;
   }

   @GetMapping("/api/viewsheet/get-principal")
   @ResponseBody
   public SetPrincipalCommand getPrincipal(
      Principal principal, HttpServletRequest request,
      @RequestParam(value = "ownRuntimeIds", required = false) List<String> ownRuntimeIds)
      throws Exception
   {
      if(securityEngine == null) {
         return null;
      }

      SetPrincipalCommand command =
         new SetPrincipalCommand(securityEngine, aiSettingsService, principal, ownRuntimeIds,
                                 request.getSession().getId());
      command.getExtensionProperties()
         .putAll(SheetExtensionSupport.get().getPrincipalProperties(principal));
      return command;
   }

   private final SecurityEngine securityEngine;
   private final AISettingsService aiSettingsService;
}
