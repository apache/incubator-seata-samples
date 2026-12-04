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

import org.apache.seata.provider.action.InventoryAction;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.io.UncheckedIOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class InventoryReceiptTest {

    @Rule
    public TemporaryFolder databaseDirectory = new TemporaryFolder();

    private InventoryLedger ledger;
    private JdbcTemplate database;

    @Before
    public void openDatabase() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:file:" + databaseDirectory.getRoot().toPath().resolve("inventory"));
        new ResourceDatabasePopulator(new ClassPathResource("sql/inventory.sql")).execute(source);
        ledger = new InventoryLedger(source);
        database = new JdbcTemplate(source);
    }

    @Test(timeout = 10000)
    public void lostResponsesConfirmOneDeductionAndOneRestoration() {
        TimeoutCommands transport = new TimeoutCommands(true);
        InventoryAction action = new InventoryActionImpl(transport, ledger);
        assertTrue(action.reduce("buy-1", 6));
        assertEquals(3, transport.deductions);
        assertInventory(94, 1);

        assertTrue(action.compensateReduce("buy-1"));
        assertEquals(3, transport.compensations);
        assertTrue(action.compensateReduce("buy-1"));
        assertInventory(100, 1);
    }

    @Test
    public void unavailableReceiptStoreIsOnlyConsultedAfterTimeouts() {
        JdbcDataSource unavailable = new JdbcDataSource();
        unavailable.setURL("jdbc:h2:file:" + databaseDirectory.getRoot().toPath().resolve("missing") + ";IFEXISTS=TRUE");
        InventoryLedger receipts = new InventoryLedger(unavailable);
        InventoryAction direct = new InventoryActionImpl(ledger, receipts);
        assertTrue(direct.reduce("buy-1", 6));
        assertTrue(direct.compensateReduce("buy-1"));
        assertInventory(100, 1);

        TimeoutCommands transport = new TimeoutCommands(true);
        InventoryAction lostReplies = new InventoryActionImpl(transport, receipts);
        assertThrows(DataAccessException.class, () -> lostReplies.reduce("buy-2", 3));
        assertEquals(3, transport.deductions);
        assertInventory(97, 2);
    }

    @Test(timeout = 10000)
    public void absentReceiptLeavesTimeoutUnknownEvenIfStockChanged() {
        assertTrue(ledger.reduce("other-order", 6));
        TimeoutCommands transport = new TimeoutCommands(false);
        InventoryAction action = new InventoryActionImpl(transport, ledger);

        UncheckedIOException timeout = assertThrows(UncheckedIOException.class, () -> action.reduce("buy-1", 6));
        assertTrue(timeout.getCause() instanceof SocketTimeoutException);
        assertEquals(3, transport.deductions);
        assertNull(ledger.findDeduction("buy-1", 6));
        assertInventory(94, 1);

        // The original delivery can still arrive after the caller's lookup.
        assertTrue(ledger.reduce("buy-1", 6));
        assertInventory(88, 2);
    }

    @Test(timeout = 10000)
    public void persistedRejectionIsDefinitiveEvenWhenAllRepliesAreLost() {
        InventoryAction action = new InventoryActionImpl(new TimeoutCommands(true), ledger);
        assertFalse(action.reduce("buy-1", 101));
        assertEquals(Boolean.FALSE, ledger.findDeduction("buy-1", 101));
        assertInventory(100, 1);
    }

    @Test(timeout = 10000)
    public void appliedDeductionDoesNotConfirmAnUndeliveredCompensation() {
        assertTrue(ledger.reduce("buy-1", 6));
        TimeoutCommands transport = new TimeoutCommands(false);
        InventoryAction action = new InventoryActionImpl(transport, ledger);

        assertThrows(UncheckedIOException.class, () -> action.compensateReduce("buy-1"));
        assertEquals(3, transport.compensations);
        assertNull(ledger.findCompensation("buy-1"));
        assertInventory(94, 1);
    }

    @Test
    public void compensationArrivingFirstStillBlocksLateDeliveryAfterReopen() {
        assertTrue(ledger.compensateReduce("buy-1"));
        openDatabase();
        assertEquals(Boolean.TRUE, ledger.findCompensation("buy-1"));
        assertFalse(ledger.reduce("buy-1", 6));
        assertTrue(ledger.compensateReduce("buy-1"));
        assertInventory(100, 1);
    }

    @Test
    public void reopeningAndInitializingPreservesStockAndRejectsChangedRequest() {
        assertTrue(ledger.reduce("buy-1", 6));
        openDatabase();
        assertEquals(Boolean.TRUE, ledger.findDeduction("buy-1", 6));
        assertTrue(ledger.reduce("buy-1", 6));
        assertThrows(IllegalArgumentException.class, () -> ledger.reduce("buy-1", 7));
        assertThrows(IllegalArgumentException.class, () -> ledger.findDeduction("buy-1", 7));
        assertInventory(94, 1);
    }

    @Test
    public void concurrentRedeliveriesShareOneReceipt() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Callable<Boolean> delivery = () -> {
                start.await(10, TimeUnit.SECONDS);
                return ledger.reduce("buy-1", 6);
            };
            Future<Boolean> first = workers.submit(delivery);
            Future<Boolean> second = workers.submit(delivery);
            assertTrue(first.get(10, TimeUnit.SECONDS));
            assertTrue(second.get(10, TimeUnit.SECONDS));
            assertInventory(94, 1);
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    public void failedReceiptWriteCannotLeaveAStockDeduction() {
        database.execute("ALTER TABLE saga_inventory_receipt ADD CONSTRAINT reject_receipt CHECK (1 = 0)");
        assertThrows(DataIntegrityViolationException.class, () -> ledger.reduce("buy-1", 6));
        assertNull(ledger.findDeduction("buy-1", 6));
        assertInventory(100, 0);

        database.execute("ALTER TABLE saga_inventory_receipt DROP CONSTRAINT reject_receipt");
        assertTrue(ledger.reduce("buy-1", 6));
        assertInventory(94, 1);
    }

    private void assertInventory(int available, int receipts) {
        assertEquals(Integer.valueOf(available),
                database.queryForObject("SELECT available FROM saga_inventory", Integer.class));
        assertEquals(Integer.valueOf(receipts),
                database.queryForObject("SELECT COUNT(*) FROM saga_inventory_receipt", Integer.class));
    }

    private class TimeoutCommands implements InventoryAction {
        private final boolean deliver;
        private int deductions;
        private int compensations;

        TimeoutCommands(boolean deliver) {
            this.deliver = deliver;
        }

        @Override
        public boolean reduce(String businessKey, int count) {
            deductions++;
            if (deliver) {
                ledger.reduce(businessKey, count);
            }
            throw new UncheckedIOException(new SocketTimeoutException("deduction timed out"));
        }

        @Override
        public boolean compensateReduce(String businessKey) {
            compensations++;
            if (deliver) {
                ledger.compensateReduce(businessKey);
            }
            throw new UncheckedIOException(new SocketTimeoutException("compensation timed out"));
        }
    }
}
