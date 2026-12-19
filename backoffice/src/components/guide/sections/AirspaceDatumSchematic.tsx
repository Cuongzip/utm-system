interface AirspaceDatumSchematicProps {
    ariaLabel: string;
    amslLabel: string;
    bandLabel: string;
    terrainLabel: string;
    mslLabel: string;
}

export function AirspaceDatumSchematic({
    ariaLabel,
    amslLabel,
    bandLabel,
    terrainLabel,
    mslLabel,
}: AirspaceDatumSchematicProps) {
    return (
        <figure className="border border-[var(--color-border-default)] bg-[var(--color-surface-base)] rounded-[4px] p-3">
            <svg viewBox="0 0 360 154" role="img" aria-label={ariaLabel} className="w-full h-auto">
                <line
                    x1="16"
                    y1="24"
                    x2="344"
                    y2="24"
                    stroke="#334155"
                    strokeWidth="1.5"
                    strokeDasharray="4 3"
                />
                <text
                    x="20"
                    y="18"
                    fill="#0F172A"
                    fontSize="10"
                    fontFamily="var(--font-ibm-plex-mono), monospace"
                    fontWeight="600"
                >
                    {amslLabel}
                </text>

                <rect
                    x="92"
                    y="38"
                    width="224"
                    height="46"
                    fill="#E2E8F0"
                    stroke="#334155"
                    strokeWidth="1.5"
                />
                <text
                    x="204"
                    y="64"
                    textAnchor="middle"
                    fill="#0F172A"
                    fontSize="10"
                    fontFamily="var(--font-ibm-plex-mono), monospace"
                    fontWeight="600"
                >
                    {bandLabel}
                </text>

                <line x1="56" y1="38" x2="56" y2="112" stroke="#0F172A" strokeWidth="1.5" />
                <line x1="48" y1="38" x2="64" y2="38" stroke="#0F172A" strokeWidth="1.5" />
                <line x1="48" y1="84" x2="64" y2="84" stroke="#0F172A" strokeWidth="1.5" />
                <line x1="48" y1="112" x2="64" y2="112" stroke="#0F172A" strokeWidth="1.5" />
                <text
                    x="44"
                    y="78"
                    textAnchor="end"
                    fill="#334155"
                    fontSize="9"
                    fontFamily="var(--font-ibm-plex-mono), monospace"
                    fontWeight="600"
                >
                    AGL
                </text>

                <path
                    d="M 16 116 Q 110 100 190 112 T 344 108 L 344 126 L 16 126 Z"
                    fill="#CBD5E1"
                    stroke="#475569"
                    strokeWidth="1.5"
                />
                <text
                    x="180"
                    y="122"
                    textAnchor="middle"
                    fill="#0F172A"
                    fontSize="9"
                    fontFamily="var(--font-ibm-plex-mono), monospace"
                    fontWeight="600"
                >
                    {terrainLabel}
                </text>

                <line x1="16" y1="138" x2="344" y2="138" stroke="#334155" strokeWidth="1.5" />
                <text
                    x="20"
                    y="150"
                    fill="#334155"
                    fontSize="9"
                    fontFamily="var(--font-ibm-plex-mono), monospace"
                    fontWeight="600"
                >
                    {mslLabel}
                </text>
            </svg>
        </figure>
    );
}
