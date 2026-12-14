package com.yggdrasil.labs.rpc.feign.client;

import feign.Client;

/** 已在内部逐次网络发送位置承担追踪的传输，外层仅保留治理。 */
interface RpcFeignSendingClient extends Client {}
