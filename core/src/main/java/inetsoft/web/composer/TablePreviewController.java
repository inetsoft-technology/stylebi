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

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

/**
 * Columns and sample rows of a database table, for the Composer's Info tab.
 */
@RestController
public class TablePreviewController {
   public TablePreviewController(TablePreviewService service) {
      this.service = service;
   }

   @GetMapping("/api/composer/table-preview")
   public ResponseEntity<TablePreviewModel> getPreview(
      @RequestParam("dataSource") String dataSource, @RequestParam("path") String path,
      Principal principal) throws Exception
   {
      TablePreviewModel preview = service.getPreview(dataSource, path, principal);
      return preview == null ?
         ResponseEntity.notFound().build() : ResponseEntity.ok(preview);
   }

   private final TablePreviewService service;
}
