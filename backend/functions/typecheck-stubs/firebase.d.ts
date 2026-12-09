// Minimal type stubs mirroring the subset of firebase-functions v6 / firebase-admin v13 APIs used by
// src/index.ts. Used ONLY by tsconfig.check.json to type-check the glue offline (the real packages
// are installed by `npm install` before deploy).
declare module "firebase-functions/v2/https" {
  export type FunctionsErrorCode =
    | "ok" | "cancelled" | "unknown" | "invalid-argument" | "deadline-exceeded" | "not-found" | "already-exists"
    | "permission-denied" | "resource-exhausted" | "failed-precondition" | "aborted" | "out-of-range"
    | "unimplemented" | "internal" | "unavailable" | "data-loss" | "unauthenticated";
  export class HttpsError extends Error {
    constructor(code: FunctionsErrorCode, message: string, details?: unknown);
    readonly code: FunctionsErrorCode;
  }
  export interface AuthData { uid: string; token: { [key: string]: unknown; email?: string; admin?: boolean } }
  export interface CallableRequest<T = any> { data: T; auth?: AuthData; rawRequest: Request }
  export interface CallableOptions { secrets?: unknown[]; enforceAppCheck?: boolean; region?: string; timeoutSeconds?: number }
  export function onCall<T = any, R = any>(opts: CallableOptions, handler: (request: CallableRequest<T>) => R | Promise<R>): unknown;
  export interface Request { method: string; path: string; headers: Record<string, string | string[] | undefined>; body: any; rawBody: Buffer }
  export interface Response { status(code: number): Response; json(body: unknown): void; send(body: unknown): void; set(field: string, value: string): Response }
  export interface HttpsOptions { secrets?: unknown[]; timeoutSeconds?: number; memory?: "256MiB" | "512MiB" | "1GiB"; concurrency?: number; cors?: boolean | string[]; region?: string; maxInstances?: number }
  export function onRequest(opts: HttpsOptions, handler: (req: Request, res: Response) => void | Promise<void>): unknown;
}
declare module "firebase-functions/v2" {
  export function setGlobalOptions(opts: { region?: string; maxInstances?: number }): void;
}
declare module "firebase-functions/params" {
  export interface SecretParam { value(): string; name: string }
  export function defineSecret(name: string): SecretParam;
}
declare module "firebase-functions/logger" {
  export function info(...args: unknown[]): void;
  export function warn(...args: unknown[]): void;
  export function error(...args: unknown[]): void;
}
declare module "firebase-admin/app" {
  export function initializeApp(): unknown;
}
declare module "firebase-admin/auth" {
  export interface DecodedIdToken { uid: string; email?: string; [key: string]: unknown }
  export interface UserRecord { uid: string; email?: string; customClaims?: { [key: string]: unknown } }
  export interface Auth {
    verifyIdToken(token: string, checkRevoked?: boolean): Promise<DecodedIdToken>;
    getUsers(ids: Array<{ uid: string }>): Promise<{ users: UserRecord[]; notFound: unknown[] }>;
    revokeRefreshTokens(uid: string): Promise<void>;
    setCustomUserClaims(uid: string, claims: object | null): Promise<void>;
    getUserByEmail(email: string): Promise<UserRecord>;
  }
  export function getAuth(): Auth;
}
declare module "firebase-admin/firestore" {
  export type DocumentData = { [field: string]: any };
  export class FieldValue {
    static increment(n: number): FieldValue;
    static delete(): FieldValue;
    static serverTimestamp(): FieldValue;
  }
  export interface SetOptions { merge?: boolean }
  export interface DocumentSnapshot { id: string; exists: boolean; ref: DocumentReference; data(): DocumentData | undefined }
  export interface QueryDocumentSnapshot extends DocumentSnapshot { data(): DocumentData }
  export interface QuerySnapshot { docs: QueryDocumentSnapshot[]; size: number; empty: boolean; forEach(cb: (d: QueryDocumentSnapshot) => void): void }
  export interface Query {
    where(field: string, op: "==" | ">" | "<" | ">=" | "<=" | "array-contains", value: unknown): Query;
    orderBy(field: string, dir?: "asc" | "desc"): Query;
    limit(n: number): Query;
    get(): Promise<QuerySnapshot>;
  }
  export interface CollectionReference extends Query {
    id: string;
    doc(id?: string): DocumentReference;
    add(data: DocumentData): Promise<DocumentReference>;
  }
  export interface DocumentReference {
    id: string;
    parent: CollectionReference & { parent: DocumentReference | null };
    collection(id: string): CollectionReference;
    get(): Promise<DocumentSnapshot>;
    set(data: DocumentData, opts?: SetOptions): Promise<unknown>;
    create(data: DocumentData): Promise<unknown>;
    update(data: DocumentData): Promise<unknown>;
    delete(): Promise<unknown>;
  }
  export interface Transaction {
    get(ref: DocumentReference): Promise<DocumentSnapshot>;
    getAll(...refs: DocumentReference[]): Promise<DocumentSnapshot[]>;
    set(ref: DocumentReference, data: DocumentData, opts?: SetOptions): Transaction;
    update(ref: DocumentReference, data: DocumentData): Transaction;
    delete(ref: DocumentReference): Transaction;
  }
  export interface WriteBatch {
    set(ref: DocumentReference, data: DocumentData, opts?: SetOptions): WriteBatch;
    delete(ref: DocumentReference): WriteBatch;
    commit(): Promise<unknown>;
  }
  export interface Firestore {
    collection(path: string): CollectionReference;
    collectionGroup(id: string): Query;
    doc(path: string): DocumentReference;
    batch(): WriteBatch;
    runTransaction<T>(fn: (tx: Transaction) => Promise<T>): Promise<T>;
  }
  export function getFirestore(): Firestore;
}
