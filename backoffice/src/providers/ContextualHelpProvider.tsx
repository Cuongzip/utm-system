"use client";

import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from "react";

export interface ContextualHelpContextValue {
    isOpen: boolean;
    openHelp: () => void;
    closeHelp: () => void;
    toggleHelp: () => void;
    setOpen: (open: boolean) => void;
}

const ContextualHelpContext = createContext<ContextualHelpContextValue | null>(null);

export function ContextualHelpProvider({ children }: { children: ReactNode }) {
    const [isOpen, setIsOpen] = useState(false);

    const openHelp = useCallback(() => setIsOpen(true), []);
    const closeHelp = useCallback(() => setIsOpen(false), []);
    const toggleHelp = useCallback(() => setIsOpen((prev) => !prev), []);

    const value = useMemo(
        () => ({
            isOpen,
            openHelp,
            closeHelp,
            toggleHelp,
            setOpen: setIsOpen,
        }),
        [isOpen, openHelp, closeHelp, toggleHelp]
    );

    return (
        <ContextualHelpContext.Provider value={value}>{children}</ContextualHelpContext.Provider>
    );
}

export function useContextualHelpOptional(): ContextualHelpContextValue | null {
    return useContext(ContextualHelpContext);
}

export function useContextualHelp(): ContextualHelpContextValue {
    const ctx = useContext(ContextualHelpContext);
    if (!ctx) {
        throw new Error("useContextualHelp must be used within a ContextualHelpProvider");
    }
    return ctx;
}
