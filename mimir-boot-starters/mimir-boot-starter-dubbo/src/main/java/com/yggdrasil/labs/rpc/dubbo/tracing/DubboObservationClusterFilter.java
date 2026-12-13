package com.yggdrasil.labs.rpc.dubbo.tracing;

import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.common.extension.Wrapper;
import org.apache.dubbo.rpc.cluster.filter.ClusterFilter;

/** 多 Module 按实际扩展类型重排时，保持 sender 的原生顺序。 */
@Activate(
        group = CommonConstants.CONSUMER,
        order = Integer.MIN_VALUE + 50,
        onClass = "io.micrometer.observation.NoopObservationRegistry")
@Wrapper(matches = "observationsender")
public final class DubboObservationClusterFilter extends DubboObservationAdapter
        implements ClusterFilter {
    public DubboObservationClusterFilter(ClusterFilter delegate) {
        super(delegate, false);
    }
}
