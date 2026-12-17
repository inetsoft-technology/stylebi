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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.awt.Font;

/**
 * Deterministic measurer: width = chars * size / 2, height = size + 4, ascent = size,
 * cap height = size * 0.7.
 */
public class FakeTextMeasurer implements TextMeasurer {
   @Override
   public float width(String text, Font font) {
      return text.length() * font.getSize() / 2f;
   }

   @Override
   public float height(Font font) {
      return font.getSize() + 4;
   }

   @Override
   public float ascent(Font font) {
      return font.getSize();
   }

   @Override
   public float capHeight(Font font) {
      return font.getSize() * 0.7f;
   }
}
