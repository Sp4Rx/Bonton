// Minimal in-memory D1Database implementation backed by node:sqlite, for unit tests only.
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";

class Stmt {
  db: DatabaseSync;
  sql: string;
  params: unknown[];
  constructor(db: DatabaseSync, sql: string, params: unknown[] = []) {
    this.db = db;
    this.sql = sql;
    this.params = params;
  }
  bind(...params: unknown[]) {
    return new Stmt(this.db, this.sql, params);
  }
  private exec() {
    return this.db.prepare(this.sql);
  }
  async first<T>(): Promise<T | null> {
    const row = this.exec().get(...(this.params as never[]));
    return (row as T) ?? null;
  }
  async all<T>() {
    const rows = this.exec().all(...(this.params as never[])) as T[];
    return { results: rows, success: true, meta: { rows_read: rows.length } };
  }
  async run() {
    const res = this.exec().run(...(this.params as never[]));
    return { success: true, meta: { rows_written: Number(res.changes) } };
  }
}

export function createD1(schemaPath: string) {
  const db = new DatabaseSync(":memory:");
  db.exec(readFileSync(schemaPath, "utf8"));
  const d1 = {
    prepare: (sql: string) => new Stmt(db, sql),
    batch: async (stmts: Stmt[]) => {
      db.exec("BEGIN");
      try {
        const out = [];
        for (const s of stmts) out.push(await s.run());
        db.exec("COMMIT");
        return out;
      } catch (e) {
        db.exec("ROLLBACK");
        throw e;
      }
    },
    raw: db,
  };
  return d1;
}
