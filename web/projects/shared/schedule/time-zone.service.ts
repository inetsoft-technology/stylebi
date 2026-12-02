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


import { Injectable } from "@angular/core";
import { ScheduleConditionModel } from "./model/schedule-condition-model";
import { TimeConditionModel } from "./model/time-condition-model";
import { TimeZoneModel } from "./model/time-zone-model";
import { getTimeZoneOffset } from "./time-zone-offset";

@Injectable({
   providedIn: "root"
})
export class TimeZoneService {
   /**
    * Add the local (client) time zone option and add the time zones that are in the conditions
    * that are missing
    * @param timeZoneOptions
    * @param conditions
    * @param taskTimeZoneId the task level time zone id, added if it is missing from the options
    */
   public updateTimeZoneOptions(timeZoneOptions: TimeZoneModel[],
                                conditions: ScheduleConditionModel[],
                                taskTimeZoneId?: string): TimeZoneModel[]
   {
      if(!timeZoneOptions) {
         return timeZoneOptions;
      }

      // add local time zone
      const localTimeZoneId = Intl.DateTimeFormat().resolvedOptions().timeZone;

      const localTimeZone = <TimeZoneModel>{
         timeZoneId: localTimeZoneId,
         label: this.getTimeZoneName(localTimeZoneId) + " (_#(js:em.scheduler.localtimezone))",
         hourOffset: "",
         minuteOffset: this.calculateTimezoneOffset(localTimeZoneId) / 60000
      };

      if(!timeZoneOptions.length || timeZoneOptions[0].label != localTimeZone.label) {
         timeZoneOptions.unshift(localTimeZone);
      }

      if(taskTimeZoneId && !timeZoneOptions.find(opt => opt.timeZoneId === taskTimeZoneId)) {
         timeZoneOptions.push(this.createTimeZoneOption(taskTimeZoneId, null));
      }

      if(!conditions) {
         return timeZoneOptions;
      }

      // add missing time zones
      for(let condition of conditions) {
         if(!condition || condition.conditionType != "TimeCondition") {
            continue;
         }

         const condTimeZoneId = (condition as TimeConditionModel).timeZone;
         const condLabel = (condition as TimeConditionModel).timeZoneLabel;

         // check if id already exists in the list
         // allow two entries with the same IANA ID but different labels to coexist
         if(!condTimeZoneId || timeZoneOptions.find(opt =>
            opt.timeZoneId === condTimeZoneId && (!condLabel || opt.label === condLabel)))
         {
            continue;
         }

         // Add missing time zone to the list of available choices.
         // For example a user added a condition with a local time zone option and then opened
         // the same task in another time zone, making the time zone option no longer available.
         // These synthetic entries do not accumulate: timeZoneOptions is rebuilt from a fresh
         // server response on each page load.
         timeZoneOptions.push(this.createTimeZoneOption(condTimeZoneId, condLabel));
      }

      return timeZoneOptions;
   }

   /**
    * Creates the option for a time zone that is missing from the list of choices.
    * @param timeZoneId the time zone id
    * @param label the stored label of the time zone, or null to use its name
    */
   public createTimeZoneOption(timeZoneId: string, label: string): TimeZoneModel {
      return <TimeZoneModel>{
         timeZoneId: timeZoneId,
         label: label ?? this.getTimeZoneName(timeZoneId),
         hourOffset: this.getUTCOffset(timeZoneId),
         minuteOffset: this.calculateTimezoneOffset(timeZoneId) / 60000
      };
   }

   /**
    * Calculates the time zone offset from utc in milliseconds
    * @param tzId time zone id
    */
   public calculateTimezoneOffset(tzId: string): number {
      return getTimeZoneOffset(tzId);
   }

   private getUTCOffset(timeZoneId: string): string {
      const now = new Date();

      // calculate UTC offset by computing milliseconds difference
      const utcDate = new Date(now.toLocaleString("en-US", {timeZone: "UTC"}));
      const tzDate = new Date(now.toLocaleString("en-US", {timeZone: timeZoneId}));
      const offsetMinutes = (tzDate.getTime() - utcDate.getTime()) / 60000;

      // calculate hours and minutes from offset
      const offsetHours = Math.floor(Math.abs(offsetMinutes) / 60);
      const minutes = Math.abs(offsetMinutes) % 60;
      const sign = offsetMinutes >= 0 ? "+" : "-";

      return `(UTC${sign}${String(offsetHours).padStart(2, "0")}:${String(minutes).padStart(2, "0")})`;
   }

   private getTimeZoneName(timeZoneId: string) {
      const formatter = new Intl.DateTimeFormat(undefined, {
         timeZone: timeZoneId,
         timeZoneName: "long"
      });

      const parts = formatter.formatToParts(new Date());
      return parts.find(part => part.type === "timeZoneName")?.value;
   }
}