import type { Metadata } from "next";
import localFont from "next/font/local";
import { Toaster } from "@/components/ui/Toaster";
import { QueryProvider } from "@/providers/QueryProvider";
import { LocaleProvider } from "@/providers/LocaleProvider";
import "./globals.css";

const ibmPlexSans = localFont({
    src: [
        { path: "./fonts/IBMPlexSans-Regular.woff2", weight: "400", style: "normal" },
        { path: "./fonts/IBMPlexSans-Medium.woff2", weight: "500", style: "normal" },
        { path: "./fonts/IBMPlexSans-SemiBold.woff2", weight: "600", style: "normal" },
        { path: "./fonts/IBMPlexSans-Bold.woff2", weight: "700", style: "normal" },
    ],
    variable: "--font-ibm-plex-sans",
    display: "swap",
    fallback: ["IBM Plex Sans", "Segoe UI", "system-ui", "-apple-system", "sans-serif"],
});

const ibmPlexMono = localFont({
    src: [
        { path: "./fonts/IBMPlexMono-Regular.woff2", weight: "400", style: "normal" },
        { path: "./fonts/IBMPlexMono-Medium.woff2", weight: "500", style: "normal" },
        { path: "./fonts/IBMPlexMono-SemiBold.woff2", weight: "600", style: "normal" },
        { path: "./fonts/IBMPlexMono-Bold.woff2", weight: "700", style: "normal" },
    ],
    variable: "--font-ibm-plex-mono",
    display: "swap",
    fallback: ["IBM Plex Mono", "Cascadia Mono", "ui-monospace", "SFMono-Regular", "monospace"],
});

export const metadata: Metadata = {
    title: {
        default: "UTM Backoffice | Unmanned Traffic Management",
        template: "%s | UTM Backoffice",
    },
    description: "Tactical Command & Control System for Unmanned Traffic Management (UTM)",
};

export default function RootLayout({
    children,
}: Readonly<{
    children: React.ReactNode;
}>) {
    return (
        <html
            lang="en"
            suppressHydrationWarning
            className={`${ibmPlexSans.variable} ${ibmPlexMono.variable} h-full antialiased`}
        >
            <body className="min-h-full flex flex-col">
                <QueryProvider>
                    <LocaleProvider>
                        {children}
                        <Toaster />
                    </LocaleProvider>
                </QueryProvider>
            </body>
        </html>
    );
}
