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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.io.Serializable;
import java.util.List;

/**
 * How a label with numbers in it gives way, so that part of a number never shows.
 *
 * @param text   the whole text.
 * @param steps  the texts that take its place, in order; the first that fits shows.
 * @param cut    true to cut the last step, which has no number then, with an ellipsis when none
 *               fits; false to drop the label.
 * @param breaks the indexes of the spaces in the text at which a line may end.
 */
public record ShortTexts(String text, List<String> steps, boolean cut, List<Integer> breaks)
   implements Serializable
{
   public ShortTexts {
      steps = List.copyOf(steps);
      breaks = List.copyOf(breaks);
   }

   /**
    * @return a text that shows whole or not at all.
    */
   static ShortTexts whole(String text) {
      return new ShortTexts(text, List.of(), false, List.of());
   }
}
