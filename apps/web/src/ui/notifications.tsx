import ConfigProvider from "antd/es/config-provider";
import notification from "antd/es/notification";
import { createContext, useContext, useEffect, useId, useRef, type PropsWithChildren, type ReactNode } from "react";

const isVitestEnv = import.meta.env.MODE === "test";

type NoticeApi = ReturnType<typeof notification.useNotification>[0];
const NoticeContext = createContext<NoticeApi | null>(null);

export function useFeedback() { return useContext(NoticeContext); }

export function FeedbackProvider({ children }: PropsWithChildren) {
  const [api, holder] = notification.useNotification({ placement: "topRight" });
  const notificationHolder = isVitestEnv
    ? <ConfigProvider theme={{ token: { motion: false } }}>{holder}</ConfigProvider>
    : holder;
  return <NoticeContext.Provider value={api}>{notificationHolder}{children}</NoticeContext.Provider>;
}

export function FeedbackBubble({ children, severity = "info", action, duration = 4, onClose }: {
  children: ReactNode;
  severity?: "error" | "info" | "success" | "warning";
  action?: ReactNode;
  duration?: number;
  onClose?: () => void;
}) {
  const api = useContext(NoticeContext);
  const key = useId();
  const closeRef = useRef(onClose);
  const unmountingRef = useRef(false);
  closeRef.current = onClose;
  // 更新相同键替换通知内容，不堆叠重复提示。
  // Updating the same key replaces content rather than stacking duplicate notices.
  useEffect(() => {
    unmountingRef.current = false;
    api?.open({ key, type: severity, title: children, actions: action, duration,
      role: severity === "error" || severity === "warning" ? "alert" : "status",
      onClose: () => {
        if (!unmountingRef.current) closeRef.current?.();
      } });
  }, [api, key, severity, children, action, duration]);
  useEffect(() => () => {
    unmountingRef.current = true;
    api?.destroy(key);
  }, [api, key]);
  return null;
}
