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
package inetsoft.web.viewsheet.command;

/**
 * Command to tell a chart that a new model for it is about to be sent, because an event
 * (e.g. brush) changed its data. The chart can drop its old picture first, so the page
 * does not have to lay out the old and the new pictures of every chart at the same time.
 * Only sent to charts that are going to be re-sent.
 */
public class ChartReloadingCommand implements ViewsheetCommand {
}
