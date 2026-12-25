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
package inetsoft.web.wiz.model;

import java.util.List;

/**
 * Response for {@code POST /api/wiz/viewsheet/geo/apply}.
 * {@code status} is "complete" when no originally-unmatched values remain, else "partial".
 */
public class GeoApplyResponse {
   public static final String STATUS_COMPLETE = "complete";
   public static final String STATUS_PARTIAL  = "partial";

   public String getStatus() {
      return status;
   }

   public void setStatus(String status) {
      this.status = status;
   }

   public List<String> getStillUnmatched() {
      return stillUnmatched;
   }

   public void setStillUnmatched(List<String> stillUnmatched) {
      this.stillUnmatched = stillUnmatched;
   }

   /**
    * The live runtimeId, echoed only when a reaped runtime was transparently restored (its id
    * changed). Null on the normal path; the client keeps its existing id when this is absent.
    */
   public String getRuntimeId() {
      return runtimeId;
   }

   public void setRuntimeId(String runtimeId) {
      this.runtimeId = runtimeId;
   }

   /** Number of manual mappings that were stored on the chart. */
   public Integer getApplied() {
      return applied;
   }

   public void setApplied(Integer applied) {
      this.applied = applied;
   }

   /**
    * Requested targets that were refused (not a feature of the map type, or ambiguous); their
    * source values stay unmatched. Empty when every target was accepted.
    */
   public List<RejectedTarget> getRejectedTargets() {
      return rejectedTargets;
   }

   public void setRejectedTargets(List<RejectedTarget> rejectedTargets) {
      this.rejectedTargets = rejectedTargets;
   }

   public static class RejectedTarget {
      public RejectedTarget() {
      }

      public RejectedTarget(String value, String target, String reason) {
         this.value = value;
         this.target = target;
         this.reason = reason;
      }

      public String getValue() {
         return value;
      }

      public void setValue(String value) {
         this.value = value;
      }

      public String getTarget() {
         return target;
      }

      public void setTarget(String target) {
         this.target = target;
      }

      public String getReason() {
         return reason;
      }

      public void setReason(String reason) {
         this.reason = reason;
      }

      private String value;
      private String target;
      private String reason;
   }

   private String status;
   private List<String> stillUnmatched;
   private Integer applied;
   private List<RejectedTarget> rejectedTargets;
   private String runtimeId;
}
