import { useCallback, useEffect, useRef } from "react";
import type { CustomDataSource, Viewer } from "cesium";

export function useMarkerDataSource(
    viewer: Viewer | null,
    isLoaded: boolean,
    dataSourceName: string
) {
    const markerDataSourceRef = useRef<CustomDataSource | null>(null);
    const markerDataSourcePromiseRef = useRef<Promise<CustomDataSource | null> | null>(null);
    const mountTokenRef = useRef<{ active: boolean }>({ active: false });

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        const token = { active: true };
        mountTokenRef.current = token;

        return () => {
            token.active = false;
            markerDataSourcePromiseRef.current = null;
            const ds = markerDataSourceRef.current;
            markerDataSourceRef.current = null;
            if (ds && !viewer.isDestroyed() && viewer.dataSources.contains(ds)) {
                viewer.dataSources.remove(ds, true);
                viewer.scene.requestRender();
            }
        };
    }, [viewer, isLoaded]);

    const ensureMarkerDataSource = useCallback(
        async (Cesium: typeof import("cesium")): Promise<CustomDataSource | null> => {
            if (!viewer || viewer.isDestroyed()) return null;
            if (
                markerDataSourceRef.current &&
                viewer.dataSources.contains(markerDataSourceRef.current)
            ) {
                return markerDataSourceRef.current;
            }
            if (markerDataSourcePromiseRef.current) {
                return markerDataSourcePromiseRef.current;
            }

            const token = mountTokenRef.current;
            const pending = (async () => {
                const ds = new Cesium.CustomDataSource(dataSourceName);
                await viewer.dataSources.add(ds);
                if (viewer.isDestroyed()) return null;
                if (
                    !token.active ||
                    mountTokenRef.current !== token ||
                    markerDataSourceRef.current
                ) {
                    if (viewer.dataSources.contains(ds)) {
                        viewer.dataSources.remove(ds, true);
                    }
                    return token.active && mountTokenRef.current === token
                        ? markerDataSourceRef.current
                        : null;
                }
                markerDataSourceRef.current = ds;
                return ds;
            })();

            markerDataSourcePromiseRef.current = pending;
            try {
                return await pending;
            } finally {
                if (markerDataSourcePromiseRef.current === pending) {
                    markerDataSourcePromiseRef.current = null;
                }
            }
        },
        [viewer, dataSourceName]
    );

    const clearMarkerEntities = useCallback(() => {
        markerDataSourceRef.current?.entities.removeAll();
    }, []);

    return { markerDataSourceRef, ensureMarkerDataSource, clearMarkerEntities };
}
