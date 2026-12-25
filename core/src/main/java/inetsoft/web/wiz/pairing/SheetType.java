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
package inetsoft.web.wiz.pairing;

/**
 * What a pairing code or session is bound to. {@link #WORKSHEET} and {@link #VIEWSHEET} name one
 * sheet runtime. {@link #COMPOSER} names a whole Composer browser tab (Bug #82242): it is bound to
 * the tab's STOMP socket and owner, never to a runtime, and may only open, create and attach
 * sheets, each of which then gets its own sheet session.
 */
public enum SheetType { WORKSHEET, VIEWSHEET, COMPOSER }
