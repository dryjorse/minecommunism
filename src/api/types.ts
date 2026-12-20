export interface Build {
  id: string;
  name: string;
  desc: string;
  created: number;
  /** player ids taking part in this build */
  members: string[];
}

export interface Colony {
  id: string;
  name: string;
  /** #rrggbb */
  color: string;
  created: number;
  /** player ids */
  members: string[];
}

export interface Item {
  id: string;
  buildId: string;
  resource: string;
  needed: number;
  /** player id, '' when free */
  assignee: string;
  gathered: number;
  done: boolean;
  created: number;
}

export interface Player {
  id: string;
  name: string;
  admin: boolean;
  created: number;
}

export interface Me {
  id: string;
  name: string;
  admin: boolean;
}

/** Everything the page shows; the server returns it from GET /api/state and from every write. */
export interface AppState {
  v: number;
  me: Me | null;
  invite: boolean;
  builds: Build[];
  items: Item[];
  colonies: Colony[];
  players: Player[];
}

export interface ActionResult extends AppState {
  assigned?: number;
  created?: string;
  freed?: number;
  /** colony id the spin landed in */
  colony?: string;
  /** token for POST /api/builds/:id/undo, valid for a few seconds */
  undo?: string;
}
