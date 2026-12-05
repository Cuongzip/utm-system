import type { Metadata } from "next";

export const metadata: Metadata = {
    title: "Weather & AIS",
};

export default function WeatherLayout({ children }: { children: React.ReactNode }) {
    return children;
}
