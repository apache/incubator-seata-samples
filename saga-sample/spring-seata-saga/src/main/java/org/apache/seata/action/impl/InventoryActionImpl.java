/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.seata.action.impl;

import java.io.UncheckedIOException;
import java.net.SocketTimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.apache.seata.provider.action.InventoryAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * @author lorne.cl
 */
public class InventoryActionImpl implements InventoryAction {

    private static final Logger LOGGER = LoggerFactory.getLogger(InventoryActionImpl.class);
    private static final int MAX_ATTEMPTS = 3;

    private final InventoryAction commands;
    private final InventoryLedger receipts;

    public InventoryActionImpl(InventoryAction commands, InventoryLedger receipts) {
        this.commands = commands;
        this.receipts = receipts;
    }

    @Override
    public boolean reduce(String businessKey, int count) {
        return confirm(businessKey, () -> commands.reduce(businessKey, count),
                () -> receipts.findDeduction(businessKey, count));
    }

    @Override
    public boolean compensateReduce(String businessKey) {
        return confirm(businessKey, () -> commands.compensateReduce(businessKey),
                () -> receipts.findCompensation(businessKey));
    }

    private boolean confirm(String businessKey, BooleanSupplier command, Supplier<Boolean> lookup) {
        for (int attempt = 1; ; attempt++) {
            try {
                return command.getAsBoolean();
            } catch (UncheckedIOException timeout) {
                if (!(timeout.getCause() instanceof SocketTimeoutException)) {
                    throw timeout;
                }
                if (attempt == MAX_ATTEMPTS) {
                    LOGGER.info("Checking the inventory receipt after {} timeouts for {}", attempt, businessKey);
                    Boolean result = lookup.get();
                    if (result == null) {
                        throw timeout;
                    }
                    return result;
                }
            }
        }
    }
}
