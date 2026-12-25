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

package inetsoft.web.wiz.controller;

import inetsoft.uql.XPrincipal;
import inetsoft.web.wiz.model.ColumnValuesExistResponse;
import inetsoft.web.wiz.model.ColumnValuesResponse;
import inetsoft.web.wiz.request.ColumnValuesExistRequest;
import inetsoft.web.wiz.request.ColumnValuesRequest;
import inetsoft.web.wiz.service.WizColumnValueService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

/** Live column values for wiz's filter-value resolution (JDBC tables only). */
@RestController
@RequestMapping("/api/wiz")
public class WizColumnValueController {
   public WizColumnValueController(WizColumnValueService service) {
      this.service = service;
   }

   @PostMapping(value = "/datasource/column-values", produces = MediaType.APPLICATION_JSON_VALUE)
   public ColumnValuesResponse listValues(@RequestBody ColumnValuesRequest request,
                                          XPrincipal principal)
   {
      return service.listValues(request, principal);
   }

   @PostMapping(value = "/datasource/column-values/exists", produces = MediaType.APPLICATION_JSON_VALUE)
   public ColumnValuesExistResponse checkExists(@RequestBody ColumnValuesExistRequest request,
                                                XPrincipal principal)
   {
      return service.checkExists(request, principal);
   }

   private final WizColumnValueService service;
}
