/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.viewsheet.controller.chart;

import inetsoft.web.adhoc.DecodeParam;
import inetsoft.web.graph.model.ChartTooltipModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.security.Principal;

@Controller
public class VSChartTooltipController {
   @Autowired
   public VSChartTooltipController(VSChartTooltipServiceProxy serviceProxy) {
      this.serviceProxy = serviceProxy;
   }

   /**
    * Get the tooltip of a point of a chart whose chart areas were created without the tooltips
    * of the points.
    */
   @GetMapping("/vschart/tooltip")
   @ResponseBody
   public ChartTooltipModel getTooltip(@DecodeParam("vsId") String vsId,
                                       @RequestParam("chartName") String chartName,
                                       @RequestParam("version") long version,
                                       @RequestParam("tipKey") int tipKey,
                                       @RequestParam(value = "tipSub", defaultValue = "-1") int tipSub,
                                       Principal principal)
      throws Exception
   {
      return serviceProxy.getTooltip(vsId, chartName, version, tipKey, tipSub, principal);
   }

   private final VSChartTooltipServiceProxy serviceProxy;
}
