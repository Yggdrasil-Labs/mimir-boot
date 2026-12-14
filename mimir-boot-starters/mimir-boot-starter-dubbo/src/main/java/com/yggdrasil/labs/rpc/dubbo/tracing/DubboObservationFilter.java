package com.yggdrasil.labs.rpc.dubbo.tracing;

import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.common.extension.Wrapper;
import org.apache.dubbo.rpc.Filter;

/** 多 Module 按实际扩展类型重排时，保持 receiver 的原生顺序。 */
@Activate(
        group = CommonConstants.PROVIDER,
        order = Integer.MIN_VALUE + 50,
        onClass = "io.micrometer.observation.NoopObservationRegistry")
@Wrapper(matches = "observationreceiver")
public final class DubboObservationFilter extends DubboObservationAdapter implements Filter {
    public DubboObservationFilter(Filter delegate) {
        super(delegate, false);
    }
}
