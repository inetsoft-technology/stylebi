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
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";

/**
 * The folder-at-a-time state of the phone Repository list (Bug #85410): the folders entered from
 * the top level, innermost last. The top level is the root node with an empty stack.
 */
export class RepositoryFolderState {
   private _stack: TreeNodeModel[] = [];

   constructor(public root: TreeNodeModel) {
   }

   get stack(): TreeNodeModel[] {
      return this._stack;
   }

   get atTop(): boolean {
      return this._stack.length === 0;
   }

   get canGoBack(): boolean {
      return !this.atTop;
   }

   /** The folder whose children are listed. */
   get current(): TreeNodeModel {
      return this.atTop ? this.root : this._stack[this._stack.length - 1];
   }

   /** The folders between the root and the current folder, root first. */
   get ancestors(): TreeNodeModel[] {
      return this.atTop ? [] : [this.root, ...this._stack.slice(0, -1)];
   }

   open(folder: TreeNodeModel): void {
      this._stack = [...this._stack, folder];
   }

   /** Climbs one level; false at the top level. */
   back(): boolean {
      if(this.atTop) {
         return false;
      }

      this._stack = this._stack.slice(0, -1);
      return true;
   }

   setStack(folders: TreeNodeModel[]): void {
      this._stack = [...folders];
   }
}
