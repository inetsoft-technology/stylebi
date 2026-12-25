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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("core")
class WizColumnValueControllerTest {
   @Test
   void delegatesBothEndpointsToTheService() throws Exception {
      WizColumnValueService service = mock(WizColumnValueService.class);
      XPrincipal p = mock(XPrincipal.class);
      ColumnValuesRequest list = new ColumnValuesRequest();
      ColumnValuesExistRequest exists = new ColumnValuesExistRequest();
      when(service.listValues(list, p)).thenReturn(new ColumnValuesResponse(true, List.of("CA"), false));
      when(service.checkExists(exists, p)).thenReturn(new ColumnValuesExistResponse(true, List.of("CA")));

      WizColumnValueController c = new WizColumnValueController(service);

      assertEquals(List.of("CA"), c.listValues(list, p).values());
      assertEquals(List.of("CA"), c.checkExists(exists, p).matches());
   }

   @Test
   void mapsUnderTheWizPrefix() throws Exception {
      assertEquals("/api/wiz",
         WizColumnValueController.class.getAnnotation(RequestMapping.class).value()[0]);
      assertArrayEquals(new String[] { "/datasource/column-values" },
         WizColumnValueController.class.getMethod("listValues", ColumnValuesRequest.class, XPrincipal.class)
            .getAnnotation(PostMapping.class).value());
      assertArrayEquals(new String[] { "/datasource/column-values/exists" },
         WizColumnValueController.class.getMethod("checkExists", ColumnValuesExistRequest.class, XPrincipal.class)
            .getAnnotation(PostMapping.class).value());
   }
}
