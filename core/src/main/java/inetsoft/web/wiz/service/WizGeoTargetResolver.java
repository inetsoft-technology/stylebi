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
package inetsoft.web.wiz.service;

import inetsoft.graph.geo.GeoMap;
import inetsoft.graph.geo.GeoPoints;
import inetsoft.graph.geo.solver.NameTable;
import inetsoft.report.internal.graph.MapData;
import inetsoft.report.internal.graph.MapHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Resolves the target a caller supplies for a manual geo mapping (a geoCode, a short name or the
 * composite display label that {@code geo/detect} advertises) to a feature id that exists on the
 * chart's map type, and rejects everything else instead of storing it as an unplottable id.
 */
final class WizGeoTargetResolver {
   /** An accepted id, or null id plus the reason the target was rejected. */
   record Result(String id, String reason) {
      boolean accepted() {
         return id != null;
      }
   }

   WizGeoTargetResolver(String type, int layer) {
      this.type = type;
      this.layer = layer;
      this.names = MapData.getNameTable(layer);
   }

   Result resolve(String code) {
      Set<String> valid = validIds();

      if(names == null) {
         // no name table (zip): the raw value must itself be a point of the type's set
         return valid != null && valid.contains(code) ? accept(code) : reject(code);
      }

      if(names.getNames().contains(code)) {
         return valid == null || valid.contains(code) ? accept(code) : reject(code);
      }

      // exact inverse of NameTable.getLabel: the composite label geo_detect lists
      List<String> byLabel = labelIndex(valid).getOrDefault(code, List.of());

      if(byLabel.size() == 1) {
         return accept(byLabel.get(0));
      }

      if(byLabel.size() > 1) {
         return new Result(null, "'" + code + "' is ambiguous on this map, it matches " +
            byLabel.size() + " features; use one of the ids " + byLabel);
      }

      // short name, abbreviation or ISO code
      String id = MapHelper.getGeoCodeByLabel(type, layer, code);

      if(id != null && (valid == null || valid.contains(id))) {
         return accept(id);
      }

      return reject(code);
   }

   private Result accept(String id) {
      return new Result(id, null);
   }

   private Result reject(String code) {
      return new Result(null, "'" + code + "' is not a feature of the " + type + " map layer");
   }

   private Map<String, List<String>> labelIndex(Set<String> valid) {
      if(labels == null) {
         labels = new HashMap<>();
         List<String> ids = new ArrayList<>(names.getNames());
         Collections.sort(ids);

         for(String id : ids) {
            if(valid != null && !valid.contains(id)) {
               continue;
            }

            String label = names.getLabel(id);

            if(label != null && !label.isEmpty()) {
               labels.computeIfAbsent(label, k -> new ArrayList<>()).add(id);
            }
         }
      }

      return labels;
   }

   /** The ids drawable on this map type, or null when they cannot be determined. */
   private Set<String> validIds() {
      if(!validLoaded) {
         validLoaded = true;

         try {
            if(MapData.isPointLayer(layer)) {
               Set<String> ids = new HashSet<>();

               if("World".equals(type)) {
                  ids.addAll(GeoPoints.WORLD.getNames());

                  for(String t : MapData.getMapTypes()) {
                     if(MapHelper.isLayerSupported(t, layer)) {
                        addPoints(ids, t);
                     }
                  }
               }
               else if(MapHelper.isLayerSupported(type, layer)) {
                  addPoints(ids, type);
               }

               valid = ids;
            }
            else if(MapHelper.isLayerSupported(type, layer)) {
               GeoMap map = MapData.getGeoMap(type, layer, false);
               valid = map == null ? null : new HashSet<>(map.getNames());
            }
            else {
               valid = Set.of();
            }
         }
         catch(Exception ex) {
            LOG.warn("Could not load the valid geo ids for type={} layer={}", type, layer, ex);
            valid = null;
         }
      }

      return valid;
   }

   private void addPoints(Set<String> ids, String t) throws Exception {
      GeoPoints points = MapData.getGeoPoints(t, layer);

      if(points != null) {
         ids.addAll(points.getNames());
      }
   }

   private final String type;
   private final int layer;
   private final NameTable names;
   private Map<String, List<String>> labels;
   private Set<String> valid;
   private boolean validLoaded;
   private static final Logger LOG = LoggerFactory.getLogger(WizGeoTargetResolver.class);
}
