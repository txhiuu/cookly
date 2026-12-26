import type {
  BroadcastChannelFactory,
  BroadcastChannelLike,
  WebLocksLike,
} from "@/features/auth/cross-tab-sync";

export interface RecordedBroadcastMessage {
  channel: string;
  payload: unknown;
}

/**
 * Deterministic in-memory BroadcastChannel bus modeling WHATWG semantics:
 * delivers messages asynchronously via microtasks to every other open channel
 * with the same name and records every wire payload for security assertions.
 */
export class MockBroadcastChannelBus {
  private channels = new Map<string, Set<MockChannelInstance>>();
  readonly recordedMessages: RecordedBroadcastMessage[] = [];

  createFactory(): BroadcastChannelFactory {
    return (channelName: string): BroadcastChannelLike =>
      this.openChannel(channelName);
  }

  asGlobalConstructor(): typeof BroadcastChannel {
    const openChannel = (name: string): MockChannelInstance =>
      this.openChannel(name);
    return class FakeBroadcastChannel implements BroadcastChannelLike {
      readonly name: string;
      private readonly inner: MockChannelInstance;

      constructor(name: string) {
        this.name = name;
        this.inner = openChannel(name);
      }

      get onmessage(): ((event: MessageEvent<unknown>) => void) | null {
        return this.inner.onmessage;
      }

      set onmessage(handler: ((event: MessageEvent<unknown>) => void) | null) {
        this.inner.onmessage = handler;
      }

      postMessage(message: unknown): void {
        this.inner.postMessage(message);
      }

      close(): void {
        this.inner.close();
      }
    } as unknown as typeof BroadcastChannel;
  }

  private openChannel(channelName: string): MockChannelInstance {
    let set = this.channels.get(channelName);
    if (!set) {
      set = new Set();
      this.channels.set(channelName, set);
    }

    const instance: MockChannelInstance = {
      onmessage: null,
      postMessage: (message: unknown) => {
        if (instance.closed) {
          return;
        }
        const cloned = structuredClone(message);
        this.recordedMessages.push({ channel: channelName, payload: cloned });
        const peers = Array.from(this.channels.get(channelName) ?? []);
        queueMicrotask(() => {
          for (const peer of peers) {
            if (peer === instance || peer.closed) {
              continue;
            }
            peer.onmessage?.({ data: structuredClone(cloned) } as MessageEvent<unknown>);
          }
        });
      },
      close: () => {
        instance.closed = true;
        instance.onmessage = null;
        this.channels.get(channelName)?.delete(instance);
      },
      closed: false,
    };

    set.add(instance);
    return instance;
  }

  reset(): void {
    for (const set of this.channels.values()) {
      for (const ch of set) {
        ch.closed = true;
        ch.onmessage = null;
      }
      set.clear();
    }
    this.channels.clear();
    this.recordedMessages.length = 0;
  }
}

interface MockChannelInstance extends BroadcastChannelLike {
  closed: boolean;
}

export interface RecordedWebLockCall {
  name: string;
  mode: string;
  hadSignal: boolean;
}

/**
 * Deterministic exclusive Web Locks coordinator supporting AbortSignal queue timeouts
 * and recording lock acquisition ordering & concurrency across simulated tabs.
 */
export class MockWebLocksCoordinator implements WebLocksLike {
  private locked = new Map<string, Promise<void>>();
  readonly calls: RecordedWebLockCall[] = [];
  activeConcurrentByLock = new Map<string, number>();
  maxConcurrentByLock = new Map<string, number>();

  request<T>(
    name: string,
    options: { mode: "exclusive"; signal?: AbortSignal },
    callback: () => Promise<T>,
  ): Promise<T> {
    this.calls.push({
      name,
      mode: options.mode,
      hadSignal: Boolean(options.signal),
    });

    const signal = options.signal;
    if (signal?.aborted) {
      const abortErr = new Error("Lock request aborted");
      abortErr.name = "AbortError";
      return Promise.reject(abortErr);
    }

    const previous = this.locked.get(name) ?? Promise.resolve();

    let releaseCurrent!: () => void;
    const currentTail = new Promise<void>((resolve) => {
      releaseCurrent = resolve;
    });

    let abortedWhileWaiting = false;

    const run = new Promise<T>((resolve, reject) => {
      const onAbort = () => {
        abortedWhileWaiting = true;
        const abortErr = new Error("Lock request timed out or aborted");
        abortErr.name = "AbortError";
        reject(abortErr);
      };

      signal?.addEventListener("abort", onAbort, { once: true });

      void previous
        .catch(() => undefined)
        .then(async () => {
          signal?.removeEventListener("abort", onAbort);
          if (abortedWhileWaiting || signal?.aborted) {
            releaseCurrent();
            return;
          }

          const currentCount = (this.activeConcurrentByLock.get(name) ?? 0) + 1;
          this.activeConcurrentByLock.set(name, currentCount);
          const maxCount = Math.max(
            this.maxConcurrentByLock.get(name) ?? 0,
            currentCount,
          );
          this.maxConcurrentByLock.set(name, maxCount);

          try {
            const value = await callback();
            resolve(value);
          } catch (err) {
            reject(err);
          } finally {
            this.activeConcurrentByLock.set(
              name,
              Math.max(0, (this.activeConcurrentByLock.get(name) ?? 1) - 1),
            );
            releaseCurrent();
          }
        });
    });

    this.locked.set(name, currentTail);
    return run;
  }
}
