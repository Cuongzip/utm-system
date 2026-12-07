import type { Metadata } from "next";
import { IBM_Plex_Mono, IBM_Plex_Sans } from "next/font/google";
import { Toaster } from "@/components/ui/Toaster";
import { QueryProvider } from "@/providers/QueryProvider";
import { LocaleProvider } from "@/providers/LocaleProvider";
import "./globals.css";

const ibmPlexSans = IBM_Plex_Sans({
    subsets: ["latin", "vietnamese"],
    weight: ["400", "500", "600", "700"],
    variable: "--font-ibm-plex-sans",
    display: "swap",
});

const ibmPlexMono = IBM_Plex_Mono({
    subsets: ["latin", "vietnamese"],
    weight: ["400", "500", "600", "700"],
    variable: "--font-ibm-plex-mono",
    display: "swap",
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
