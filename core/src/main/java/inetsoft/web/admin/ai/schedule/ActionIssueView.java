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
package inetsoft.web.admin.ai.schedule;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A stored value of a viewsheet action that the admin read could not represent and left out of
 * the action, so the rest of the action could still be shown. No server path is carried.
 *
 * @param actionIndex the index of the action in the task's action list.
 * @param kind        {@code "saveFormat"} or {@code "emailFormat"}.
 * @param formatId    the Save to Disk format id, for {@code "saveFormat"}.
 * @param value       the email file format text, for {@code "emailFormat"}.
 * @param message     what was skipped and why it cannot be sent back.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ActionIssueView(int actionIndex, String kind, Integer formatId, String value,
                              String message)
{
}
