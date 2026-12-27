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
package inetsoft.uql.viewsheet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85328: the values derived from the stops and the direction are not part of the JSON, each
 * java.awt.Color serializes its ICC profile and none of the derived values can be written back.
 */
@Tag("core")
class GradientColorJsonTest {
   @Test
   void onlyTheStoredPropertiesAreSerialized() throws Exception {
      GradientColor gradient = new GradientColor();
      gradient.setApply(true);
      gradient.setDirection("linear");
      gradient.setAngle(90);
      gradient.setColors(new GradientColor.ColorStop[] { new GradientColor.ColorStop("#ff0000", 0),
                                           new GradientColor.ColorStop("#0000ff", 100) });
      ObjectMapper mapper = new ObjectMapper();

      JsonNode json = mapper.readTree(mapper.writeValueAsString(gradient));

      Set<String> names = new HashSet<>();
      json.fieldNames().forEachRemaining(names::add);
      assertEquals(Set.of("apply", "direction", "angle", "colors"), names);
      assertEquals(gradient, mapper.treeToValue(json, GradientColor.class));
   }
}
