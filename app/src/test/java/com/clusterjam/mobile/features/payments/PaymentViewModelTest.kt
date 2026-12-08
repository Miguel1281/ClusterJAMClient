package com.clusterjam.mobile.features.payments

import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.auth.domain.model.*
import com.clusterjam.mobile.features.payments.domain.*
import com.clusterjam.mobile.features.payments.presentation.PaymentViewModel
import com.clusterjam.mobile.testutils.FakeAuthRepository
import com.clusterjam.mobile.testutils.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PaymentViewModelTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val id = "11111111-1111-4111-8111-111111111111"
    private val summary =
        PaymentSummary(
            id,
            "22222222-2222-4222-8222-222222222222",
            PaymentStatus.PENDIENTE,
            59_900,
            "MXN",
        )

    private fun auth() =
        FakeAuthRepository().apply {
            states.value =
                SessionState.Authenticated(
                    VerifiedIdentity("buyer-a", "buyer@example.com", AppRole.CLIENT),
                )
        }

    private class Repository(var value: PaymentSummary) : PaymentRepository {
        var preparations = 0
        var read: suspend () -> Result<PaymentSummary> = { Result.success(value) }

        override suspend fun summary(paymentId: String) = read()

        override suspend fun prepare(paymentId: String): Result<PaymentLaunch> {
            preparations++
            return Result.success(PaymentLaunch(paymentId, "pi_example_secret_example"))
        }
    }

    @Test
    fun stripeCompletionWaitsForServerAccreditationAndNeverEnablesAnotherPayment() = runTest {
        val repo = Repository(summary)
        val vm = PaymentViewModel(repo, auth())
        vm.load(id)
        vm.onVisible()
        assertNotNull(vm.preparePayment())
        vm.onSheetCompleted()
        runCurrent()
        assertTrue(vm.uiState.value.confirming)
        assertEquals(PaymentStatus.PENDIENTE, vm.uiState.value.summary?.status)
        assertFalse(vm.uiState.value.canPay)
        repo.value = summary.copy(status = PaymentStatus.PAGADO)
        vm.refresh()
        runCurrent()
        assertEquals(PaymentStatus.PAGADO, vm.uiState.value.summary?.status)
        assertFalse(vm.uiState.value.confirming)
        assertFalse(vm.uiState.value.canPay)
        vm.onHidden()
    }

    @Test
    fun aChangedAmountRequiresReviewBeforeOpeningStripe() = runTest {
        val repo = Repository(summary)
        val vm = PaymentViewModel(repo, auth())
        vm.load(id)
        repo.value = summary.copy(amountCents = 70_000)
        assertNull(vm.preparePayment())
        assertEquals(70_000L, vm.uiState.value.summary?.amountCents)
        assertEquals(R.string.payment_amount_changed, vm.uiState.value.message)
        assertEquals(0, repo.preparations)
    }

    @Test
    fun repeatedTapsDoNotOpenTwoSheetsAndDismissalDoesNotCancelThePayment() = runTest {
        val repo = Repository(summary)
        val vm = PaymentViewModel(repo, auth())
        vm.load(id)
        assertNotNull(vm.preparePayment())
        assertNull(vm.preparePayment())
        assertEquals(1, repo.preparations)
        vm.onSheetCanceled()
        assertEquals(PaymentStatus.PENDIENTE, vm.uiState.value.summary?.status)
        assertTrue(vm.uiState.value.canPay)
    }

    @Test
    fun sessionChangeDiscardsLateResponsesAndPaymentData() = runTest {
        val repo = Repository(summary)
        val session = auth()
        val vm = PaymentViewModel(repo, session)
        val deferred = CompletableDeferred<Result<PaymentSummary>>()
        repo.read = { deferred.await() }
        vm.load(id)
        session.states.value = SessionState.Unauthenticated
        deferred.complete(Result.success(summary))
        runCurrent()
        assertNull(vm.uiState.value.summary)
        assertFalse(vm.uiState.value.canPay)
        assertNull(vm.preparePayment())
    }

    @Test
    fun stripeResultSurvivesIdentityReverificationWithoutExposingCachedData() = runTest {
        val repo = Repository(summary)
        val session = auth()
        val verified = session.states.value
        val saved = androidx.lifecycle.SavedStateHandle()
        val vm = PaymentViewModel(repo, session, saved)
        vm.load(id)
        assertNotNull(vm.preparePayment())
        session.states.value = SessionState.Checking
        runCurrent()
        assertNull(vm.uiState.value.summary)
        assertNull(vm.resumablePaymentId("buyer-a"))
        vm.onSheetCompleted()
        repo.value = summary.copy(status = PaymentStatus.PAGADO)
        session.states.value = verified
        runCurrent()
        assertEquals(id, vm.resumablePaymentId("buyer-a"))
        assertEquals(PaymentStatus.PAGADO, vm.uiState.value.summary?.status)
        assertFalse(
            saved.keys().any {
                saved.get<Any>(it).toString().contains("pi_example_secret_example")
            },
        )
    }

    @Test
    fun restoredReferenceIsDiscardedWhenAnotherCustomerSignsIn() = runTest {
        val repo = Repository(summary)
        val session = auth()
        val vm = PaymentViewModel(repo, session)
        vm.load(id)
        assertNotNull(vm.preparePayment())
        session.states.value = SessionState.Checking
        session.states.value =
            SessionState.Authenticated(
                VerifiedIdentity("buyer-b", "other@example.com", AppRole.CLIENT),
            )
        runCurrent()
        vm.onSheetCompleted()
        assertNull(vm.resumablePaymentId("buyer-b"))
        assertNull(vm.uiState.value.summary)
        assertFalse(vm.uiState.value.confirming)
    }
}
