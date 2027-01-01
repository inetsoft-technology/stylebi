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
package inetsoft.web.composer;

import inetsoft.sree.security.PermissionRequestScope;
import inetsoft.web.composer.model.WorksheetSearchRequest;
import inetsoft.web.composer.model.WorksheetSearchResult;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

/**
 * Bug #86431: the search of the worksheet Insert tab.
 */
@RestController
public class WorksheetSearchController {
   public WorksheetSearchController(WorksheetSearchService searchService) {
      this.searchService = searchService;
   }

   @PostMapping("/api/composer/ws/insert/search")
   public WorksheetSearchResult search(@RequestBody WorksheetSearchRequest request,
                                       Principal principal)
      throws Exception
   {
      try(PermissionRequestScope.Handle scope = PermissionRequestScope.open()) {
         return searchService.search(request, principal);
      }
   }

   private final WorksheetSearchService searchService;
}
