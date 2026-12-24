export interface Build {
  id: string;
  name: string;
  desc: string;
  created: number;
  /** player ids taking part in this build */
  members: string[];
  /** players from outside the colony, invited to this build only */
  helpers?: string[];
  /** '' = shared by everyone signed in; otherwise only this colony, the helpers and the admin receive it */
  colonyId: string;
  /** inactive: left out of tasks, nothing can be marked or taken */
  off?: boolean;
  /** things to craft; the server keeps raw-resource shares in line with them */
  goals: Goal[];
  /** the list follows a builder of MineColonies, sent by the mod; `end` is absent while it is being built */
  game?: { progress: number; t: number; end?: 'done' | 'cancel' | 'gone' };
  craft: Craft;
}

export interface Amount { name: string; qty: number }
export interface Goal extends Amount {
  id: string;
  /** how many are already crafted */
  made: number;
  /** already in the builder's hut (builds that follow the game) */
  have?: number;
}

/** goals broken down by the current recipes */
export interface Craft {
  /** from the finished thing towards raw resources */
  steps: { name: string; qty: number; made: number; from: Amount[] }[];
  roots: Amount[];
  /** recipes changed since the shares were calculated */
  stale: boolean;
}

export interface Recipe {
  id: string;
  name: string;
  /** pieces per craft */
  out: number;
  from: Amount[];
  /** brought from the game by the mod */
  game?: boolean;
}

export interface Colony {
  id: string;
  name: string;
  /** #rrggbb */
  color: string;
  created: number;
  /** player id, '' when nobody is appointed; manages the colony's builds */
  owner: string;
  /** player ids */
  members: string[];
  /** name, owner and members come from MineColonies through the mod */
  linked?: boolean;
  /** nicks in the game nobody has signed in with yet / who are in another colony here */
  missing?: string[];
  conflicts?: string[];
}

/** A colony sent by the mod, waiting for the admin. */
export interface ColonyRequest {
  id: string;
  host: string;
  name: string;
  /** nicks in the game */
  owner: string;
  members: string[];
  ignored: boolean;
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
  /** raw resource for the build's goals; the server keeps its amount in line with them */
  craft?: boolean;
  created: number;
}

export interface Player {
  id: string;
  name: string;
  admin: boolean;
  created: number;
  /** admin only: nick in the game, and whether the mod is bound to a computer */
  mc?: string;
  device?: boolean;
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
  recipes: Recipe[];
  /** nameKey of a thing → hash of its picture, served at /api/icons/<hash> */
  icons: Record<string, string>;
  /** nameKey of a thing → id of the place (shared/places.json) the admin put it in */
  places: Record<string, string>;
  players: Player[];
  /** admin only */
  requests?: ColonyRequest[];
}

export interface ActionResult extends AppState {
  assigned?: number;
  created?: string;
  freed?: number;
  /** colony id the spin landed in */
  colony?: string;
  /** how many builds a recipe change recounted */
  recounted?: number;
  /** token for POST /api/builds/:id/undo or /api/recipes/undo, valid for a few seconds */
  undo?: string;
}
