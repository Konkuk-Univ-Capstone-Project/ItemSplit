export type ApiEnvelope<T> = {
  success: boolean;
  data: T | null;
  error: {
    code: string;
    message: string;
    details: Array<{ field: string; rejectedValue: string | null; reason: string }>;
  } | null;
};

export type AuthSession = {
  userId: number;
  email: string;
  nickname: string;
  accessToken: string;
  tokenType: string;
  expiresIn: number;
};

export type RecentRoom = {
  roomId: number;
  roomName: string;
  owner?: boolean;
};

export type RoomMember = {
  memberId: number;
  userId: number | null;
  email: string | null;
  nickname: string;
  linked: boolean;
  owner: boolean;
};

export type ReceiptSummary = {
  receiptId: number;
  roomId: number;
  name: string;
  sourceType: 'MANUAL' | 'IMAGE_UPLOAD';
  payerMemberId: number | null;
  payerNickname: string | null;
  itemsTotal: number;
  purchasedAt: string | null;
  createdAt: string;
};

export type ReceiptItem = {
  itemId: number;
  name: string;
  price: number;
  quantity: number;
  memberIds: number[];
  excludedFromSettlement: boolean;
};

export type ItemWriteRequest = Pick<ReceiptItem, 'name' | 'price' | 'quantity'>;

export type ItemWriteResult = Omit<ReceiptItem, 'memberIds'> & {
  receiptId: number;
};

export type ReceiptDetail = ReceiptSummary & {
  items: ReceiptItem[];
};

export type ReceiptOcrJob = {
  jobId: number;
  receiptId: number;
  status: 'PENDING' | 'PROCESSING' | 'REVIEWABLE' | 'PARTIALLY_FAILED' | 'FAILED';
  provider: string;
  requestedByUserId: number;
  images: Array<{
    imageId: number;
    status: string;
    errorCode: string | null;
    manuallyCovered: boolean;
    retryable: boolean;
    attemptCount: number;
    candidates: { storeName: string | null; purchasedAt: string | null; totalAmount: number | null } | null;
  }>;
  draft: {
    status: 'EDITING' | 'APPLIED';
    revision: number;
    itemsTotal: number | null;
    warnings: string[];
    blockers: string[];
    items: Array<{
      draftItemId: number;
      imageId: number | null;
      memberIds: number[];
      excludedFromSettlement: boolean;
      removed: boolean;
      name: string | null;
      price: number | null;
      quantity: number | null;
      ocr: { unitPrice?: number | null; derivedUnitPrice?: number | null; lineAmount: number | null; detail?: OcrSourceDetail | null };
      issues: string[];
      warnings: string[];
    }>;
  };
};

export type SettlementMember = {
  memberId: number;
  userId: number | null;
  nickname: string;
  linked: boolean;
  burden: number;
  paid: number;
  net: number;
};

export type Settlement = {
  roomId: number;
  roomName: string;
  members: SettlementMember[];
  ready: boolean;
  issues: Array<{ code: string; receiptId: number; receiptName?: string; itemId: number | null; message: string }>;
};

export type SharedSettlement = Omit<Settlement, 'ready' | 'issues' | 'members'> & {
  members: Array<Omit<SettlementMember, 'userId' | 'linked'>>;
  shareExpiresAt: string;
  readOnly: boolean;
};

export type Assignee = {
  memberId: number;
  userId: number | null;
  email: string | null;
  nickname: string;
  linked: boolean;
};

export type AssigneesResult = {
  roomId: number;
  receiptId: number;
  itemId: number;
  itemName: string;
  assignees: Assignee[];
};

export type OcrDraftWrite = {
  revision: number;
  coveredImageIds: number[];
  items: Array<{
    draftItemId: number | null;
    name: string | null;
    price: number | null;
    quantity: number | null;
    memberIds: number[];
    excludedFromSettlement: boolean;
    removed: boolean;
  }>;
};

export type ReceiptImage = {
  imageId: number;
  order: number;
  url: string;
  expiresAt: string;
  contentType: string;
};
export type OcrPoint = { x: number; y: number };
export type OcrSourceDetail = Partial<Record<'name' | 'quantity' | 'unitPrice' | 'lineAmount', { box?: OcrPoint[] }>>;
