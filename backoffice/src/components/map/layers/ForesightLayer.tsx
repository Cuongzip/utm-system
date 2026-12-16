import { memo } from "react";
import { useForesightEntities, type ForesightLayerProps } from "./useForesightEntities";

export const ForesightLayer = memo(function ForesightLayer(props: ForesightLayerProps) {
    useForesightEntities(props);
    return null;
});
