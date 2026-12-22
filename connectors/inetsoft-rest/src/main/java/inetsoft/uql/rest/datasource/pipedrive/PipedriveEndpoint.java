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
package inetsoft.uql.rest.datasource.pipedrive;

import inetsoft.uql.rest.json.AbstractEndpoint;

import java.util.Objects;

public class PipedriveEndpoint extends AbstractEndpoint {
   /**
    * Gets the largest page size, sent as the {@code limit} query parameter, that Pipedrive accepts
    * for this endpoint.
    *
    * @return the page size, or 0 when the endpoint takes the default
    *         {@link PipedriveQuery#DEFAULT_PAGE_LIMIT}.
    */
   public int getPageLimit() {
      return pageLimit;
   }

   public void setPageLimit(int pageLimit) {
      this.pageLimit = pageLimit;
   }

   @Override
   public boolean equals(Object o) {
      if(this == o) return true;
      if(o == null || getClass() != o.getClass()) return false;
      if(!super.equals(o)) return false;
      PipedriveEndpoint that = (PipedriveEndpoint) o;
      return pageLimit == that.pageLimit;
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), pageLimit);
   }

   private int pageLimit;
}
