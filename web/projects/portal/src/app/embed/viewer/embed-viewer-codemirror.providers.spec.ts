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
import { TestBed } from "@angular/core/testing";
import { CodemirrorService } from "../../../../../shared/util/codemirror/codemirror.service";
import { DefaultCodemirrorService } from "../../../../../shared/util/codemirror/default-codemirror.service";
import { EMBED_VIEWER_CODEMIRROR_PROVIDERS } from "./embed-viewer-codemirror.providers";

describe("EMBED_VIEWER_CODEMIRROR_PROVIDERS", () => {
   it("resolves CodemirrorService to the real implementation, not the null base (Bug #84292)", () => {
      TestBed.configureTestingModule({ providers: [...EMBED_VIEWER_CODEMIRROR_PROVIDERS] });
      const service = TestBed.inject(CodemirrorService);
      expect(service).toBeInstanceOf(DefaultCodemirrorService);

      const el = document.createElement("textarea");
      document.body.appendChild(el);
      expect(service.createCodeMirrorInstance(el, {})).not.toBeNull();
   });
});
