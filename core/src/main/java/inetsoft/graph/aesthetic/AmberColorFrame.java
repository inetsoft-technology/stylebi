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
package inetsoft.graph.aesthetic;

/**
 * A sequential house ramp, tuned to clear both the light canvas and the dark surface. A dark chart
 * draws the second table, where the high values are the bright ones; light and classic charts and
 * contours draw the first. The stops are derived rather than picked; ChartRampDerivation holds the
 * rules and HouseRampTest pins both tables to them.
 *
 * @version 15.0
 * @author InetSoft Technology
 */
public class AmberColorFrame extends HouseSequentialColorFrame {
   @Override
   protected String[] getColorRamps() {
      return new String[] { "d5cbbfd8bc97d7a367c98737b16b208b55285a3f29" };
   }

   @Override
   protected String getDarkRamp() {
      return "835d3eae6c35cc7c27db943ce0aa6cdabf9cd5cbbf";
   }

   private static final long serialVersionUID = 1L;
}
