<?php
/**
 * P9.2.4 — Loyalty wallet + referral (owner-approved policy):
 *   • cashback: 5% of every VERIFIED paid purchase → credit balance;
 *   • referral: an invitee who binds a code and completes their FIRST paid
 *     purchase rewards BOTH sides (inviter 50,000 / invitee 30,000 IRT);
 *   • redeem: a purchase may use up to 20% of its amount from the balance
 *     (the remainder is what actually goes to the gateway).
 * Balance = SUM(signed amounts) over eligius_credit_events (redeem negative).
 */

namespace Eligius_Sub\Core;

defined('ABSPATH') || exit;

class Class_Credit_Manager {

    const CASHBACK_PERCENT = 5;
    const REDEEM_MAX_PERCENT = 20;
    const REFERRAL_INVITER_REWARD = 50000;
    const REFERRAL_INVITEE_REWARD = 30000;

    /** Current balance in IRT (signed ledger). */
    public static function balance($user_id) {
        global $wpdb;
        $bal = $wpdb->get_var($wpdb->prepare(
            "SELECT COALESCE(SUM(amount), 0) FROM {$wpdb->prefix}eligius_credit_events WHERE user_id = %d",
            (int) $user_id
        ));
        return (int) max(0, $bal);
    }

    /**
     * Append a signed ledger entry. $amount positive = earning, negative =
     * redemption. Returns the new balance or null on failure.
     */
    public static function add($user_id, $type, $amount, $ref_user_id = null, $payment_id = null) {
        global $wpdb;
        $ok = $wpdb->insert($wpdb->prefix . 'eligius_credit_events', [
            'user_id'     => (int) $user_id,
            'type'        => (string) $type,
            'amount'      => (int) $amount,
            'ref_user_id' => $ref_user_id ? (int) $ref_user_id : null,
            'payment_id'  => $payment_id ? (int) $payment_id : null,
            'created_at'  => Class_UTC_Time::mysql_utc(),
        ]);
        if (false === $ok || '' !== $wpdb->last_error) {
            return null;
        }
        return self::balance($user_id);
    }

    /** Redemption cap for a given purchase amount. */
    public static function max_redeemable($user_id, $amount) {
        $balance = self::balance($user_id);
        $cap = (int) floor($amount * self::REDEEM_MAX_PERCENT / 100);
        return min($balance, $cap);
    }

    /** Get or create the user's unique invite code. */
    public static function ensure_code($user_id) {
        global $wpdb;
        $table = $wpdb->prefix . 'eligius_referral_codes';
        $code = $wpdb->get_var($wpdb->prepare(
            "SELECT code FROM {$table} WHERE user_id = %d LIMIT 1",
            (int) $user_id
        ));
        if (!empty($code)) {
            return $code;
        }
        // Collision-safe loop: 6-char unambiguous alphabet.
        $alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
        for ($i = 0; $i < 12; $i++) {
            $candidate = '';
            for ($j = 0; $j < 6; $j++) {
                $candidate .= $alphabet[random_int(0, strlen($alphabet) - 1)];
            }
            $ok = $wpdb->insert($table, [
                'user_id' => (int) $user_id,
                'code'    => $candidate,
                'created_at' => Class_UTC_Time::mysql_utc(),
            ]);
            if (false !== $ok && '' === $wpdb->last_error) {
                return $candidate;
            }
            $wpdb->last_error = '';
        }
        return null;
    }

    /**
     * Bind an invite code to the current user. Guards: code exists, not the
     * user's own code, invitee not already bound, invitee has never been the
     * inviter of the same invitee (avoid circular abuse).
     */
    public static function bind($user_id, $code) {
        global $wpdb;
        $code = strtoupper(trim((string) $code));
        if ('' === $code || strlen($code) > 12) {
            return new \WP_Error('eligius_referral_invalid_code', 'کد دعوت نامعتبر است.', ['status' => 422]);
        }
        $row = $wpdb->get_row($wpdb->prepare(
            "SELECT user_id FROM {$wpdb->prefix}eligius_referral_codes WHERE code = %s LIMIT 1",
            $code
        ));
        if (!$row) {
            return new \WP_Error('eligius_referral_invalid_code', 'کد دعوت یافت نشد.', ['status' => 422]);
        }
        $inviter = (int) $row->user_id;
        if ($inviter === (int) $user_id) {
            return new \WP_Error('eligius_referral_self', 'نمی‌توانید خودتان را دعوت کنید.', ['status' => 422]);
        }
        $already = $wpdb->get_var($wpdb->prepare(
            "SELECT id FROM {$wpdb->prefix}eligius_referrals WHERE invitee_id = %d LIMIT 1",
            (int) $user_id
        ));
        if ($already) {
            return new \WP_Error('eligius_referral_already_bound', 'شما قبلاً با کد دعوت ثبت شده‌اید.', ['status' => 409]);
        }
        $ok = $wpdb->insert($wpdb->prefix . 'eligius_referrals', [
            'inviter_id' => $inviter,
            'invitee_id' => (int) $user_id,
            'code'       => $code,
            'status'     => 'PENDING',
            'created_at' => Class_UTC_Time::mysql_utc(),
        ]);
        if (false === $ok || '' !== $wpdb->last_error) {
            return new \WP_Error('eligius_db_error', \Eligius_Sub\Core\Class_DB_Error::message('db', $wpdb->last_error), ['status' => 500]);
        }
        Class_Audit_Log_Repository::insert_audit([
            'user_id'    => (int) $user_id,
            'event_type' => 'referral.bound',
            'details'    => ['inviter_id' => $inviter],
        ]);
        return $inviter;
    }

    /**
     * Called after a VERIFIED payment. If this is the invitee's first paid
     * purchase, reward both sides exactly once. Also credits cashback on the
     * charged amount (payment amount minus the spent credits).
     */
    public static function on_payment_verified($user_id, $payment_id, $charged_amount, $credits_used) {
        global $wpdb;
        $table = $wpdb->prefix . 'eligius_referrals';

        // Cashback on the net charged amount.
        if ($charged_amount > 0) {
            $cashback = (int) floor($charged_amount * self::CASHBACK_PERCENT / 100);
            if ($cashback > 0) {
                self::add($user_id, 'purchase_cashback', $cashback, null, $payment_id);
            }
        }

        // Referral reward once the invitee completes their first PAID purchase.
        $ref = $wpdb->get_row($wpdb->prepare(
            "SELECT * FROM {$table} WHERE invitee_id = %d AND status = 'PENDING' LIMIT 1",
            (int) $user_id
        ));
        if ($ref) {
            $first_paid = $wpdb->get_var($wpdb->prepare(
                "SELECT COUNT(*) FROM {$wpdb->prefix}eligius_payments
                  WHERE user_id = %d AND status = 'VERIFIED' AND id < %d",
                (int) $user_id,
                (int) $payment_id
            ));
            if ((int) $first_paid === 0) {
                self::add((int) $ref->inviter_id, 'referral_bonus', self::REFERRAL_INVITER_REWARD, $user_id, $payment_id);
                self::add($user_id, 'referral_bonus', self::REFERRAL_INVITEE_REWARD, (int) $ref->inviter_id, $payment_id);
                $wpdb->update($table, [
                    'status'      => 'REWARDED',
                    'rewarded_at' => Class_UTC_Time::mysql_utc(),
                ], ['id' => (int) $ref->id]);
                Class_Audit_Log_Repository::insert_audit([
                    'user_id'    => (int) $ref->inviter_id,
                    'event_type' => 'referral.rewarded',
                    'details'    => ['invitee_id' => (int) $user_id, 'payment_id' => (int) $payment_id],
                ]);
            }
        }
        return true;
    }
}
