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

import java.io.Serializable;
import java.util.List;

/**
 * A positioned line of runs; x and top are relative to its cell.
 */
public final class ResolvedLine implements Serializable {
   public ResolvedLine(int x, int top, int width, int height, int ascent,
                       List<ResolvedRun> runs)
   {
      this.x = x;
      this.top = top;
      this.width = width;
      this.height = height;
      this.ascent = ascent;
      this.runs = runs;
   }

   public int getX() {
      return x;
   }

   public int getTop() {
      return top;
   }

   public int getWidth() {
      return width;
   }

   public int getHeight() {
      return height;
   }

   public int getAscent() {
      return ascent;
   }

   public List<ResolvedRun> getRuns() {
      return runs;
   }

   private final int x;
   private final int top;
   private final int width;
   private final int height;
   private final int ascent;
   private final List<ResolvedRun> runs;
}
