package com.yggdrasil.labs.rpc.dubbo.tracing;

import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.cluster.filter.ClusterFilter;
import org.apache.dubbo.rpc.model.ApplicationModel;
import org.apache.dubbo.tracing.filter.ObservationSenderFilter;

/** 在原生扩展边界退让，保留包裹它的应用 wrapper 及原生禁用路径。 */
@Activate(
        group = CommonConstants.CONSUMER,
        order = Integer.MIN_VALUE + 50,
        onClass = "io.micrometer.observation.NoopObservationRegistry")
public final class DubboObservationSender extends DubboObservationAdapter implements ClusterFilter {
    public DubboObservationSender(ApplicationModel applicationModel) {
        super(new ObservationSenderFilter(applicationModel), true);
    }
}
