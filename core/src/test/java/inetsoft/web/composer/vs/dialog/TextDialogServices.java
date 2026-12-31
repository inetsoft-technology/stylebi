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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import inetsoft.web.vswizard.service.VSWizardTemporaryInfoService;
import org.springframework.context.ApplicationContext;

import static org.mockito.Mockito.mock;

/**
 * The services behind the text dialog on an open sheet, with the real ones wherever they decide
 * what is read and written.
 */
public final class TextDialogServices {
   public TextDialogServices(ApplicationContext context) {
      ViewsheetService engine = context.getBean(ViewsheetService.class);
      CoreLifecycleService lifecycle = context.getBean(CoreLifecycleService.class);
      DataSourceRegistry registry = context.getBean(DataSourceRegistry.class);
      VSAssemblyInfoHandler handler = new VSAssemblyInfoHandler(
         lifecycle, context.getBean(DataRefModelFactoryService.class),
         context.getBean(ParameterService.class), registry, permissions);
      dialogs = new VSDialogService(context.getBean(SecurityEngine.class),
                                    context.getBean(inetsoft.report.LibManagerProvider.class));
      VSObjectPropertyService properties = new VSObjectPropertyService(
         lifecycle, mock(VSColumnHandler.class), context.getBean(VSObjectTreeService.class),
         handler, mock(VSWizardTemporaryInfoService.class), new VSCompositionService(),
         mock(SharedFilterService.class), registry, permissions);
      text = new TextPropertyDialogService(
         properties, new VSOutputService(mock(VSColumnHandler.class), engine), engine, dialogs,
         new VSTrapService(registry), handler, permissions);
   }

   public final QueryManagerService permissions = mock(QueryManagerService.class);
   public final VSDialogService dialogs;
   public final TextPropertyDialogService text;
}
