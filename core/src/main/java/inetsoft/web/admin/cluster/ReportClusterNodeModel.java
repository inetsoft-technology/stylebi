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
package inetsoft.web.admin.cluster;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.sree.internal.cluster.ClusterTlsStatus;
import org.immutables.serial.Serial;
import org.immutables.value.Value;

import javax.annotation.Nullable;
import java.io.Serializable;

@Value.Immutable
@Serial.Structural
@JsonSerialize(as = ImmutableReportClusterNodeModel.class)
@JsonDeserialize(as = ImmutableReportClusterNodeModel.class)
public interface ReportClusterNodeModel extends Serializable {
   String server();
   String status();

   /**
    * Whether the running server uses TLS, or {@code null} if it is not known.
    */
   @Nullable ClusterTlsStatus tls();

   static Builder builder() {
      return new Builder();
   }

   final class Builder extends ImmutableReportClusterNodeModel.Builder {
   }
}
