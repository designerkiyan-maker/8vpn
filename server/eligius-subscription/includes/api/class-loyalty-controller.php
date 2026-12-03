<?php
/**
 * P9.2.4 — Loyalty / referral REST endpoints.
 *   GET  /credits/me      → balance + recent ledger
 *   GET  /referrals/me    → my invite code + stats
 *   POST /referrals/bind  → bind an invite code (body: {code})
 */

namespace Eligius_Sub\Api;

defined('ABSPATH') || exit;

use Eligius_Sub\Core\Class_Credit_Manager;

class Class_Loyalty_Controller extends Class_Api_Controller {

    private static $instance = null;

    public static function instance() {
        if (null === self::$instance) {
            self::$instance = new self();
        }
        return self::$instance;
    }

    private function __construct() {
        add_action('rest_api_init', [$this, 'register_routes']);
    }

    public function register_routes() {
        register_rest_route(self::NAMESPACE_V1, '/credits/me', [
            'methods'             => 'GET',
            'callback'            => [$this, 'route_credits_me'],
            'permission_callback' => [self::class, 'permission_user_global'],
        ]);
        register_rest_route(self::NAMESPACE_V1, '/referrals/me', [
            'methods'             => 'GET',
            'callback'            => [$this, 'route_referrals_me'],
            'permission_callback' => [self::class, 'permission_user_global'],
        ]);
        register_rest_route(self::NAMESPACE_V1, '/referrals/bind', [
            'methods'             => 'POST',
            'callback'            => [$this, 'route_referrals_bind'],
            'permission_callback' => [self::class, 'permission_user_global'],
        ]);
    }

    public function route_credits_me() {
        $user_id = get_current_user_id();
        $balance = Class_Credit_Manager::balance($user_id);
        $events = $GLOBALS['wpdb']->get_results($GLOBALS['wpdb']->prepare(
            "SELECT type, amount, ref_user_id, payment_id, created_at
               FROM {$GLOBALS['wpdb']->prefix}eligius_credit_events
              WHERE user_id = %d ORDER BY id DESC LIMIT 20",
            $user_id
        ));
        return self::ok([
            'balance_irt' => $balance,
            'recent'      => array_map(function ($e) {
                return [
                    'type'       => (string) $e->type,
                    'amount'     => (int) $e->amount,
                    'ref_user_id'=> $e->ref_user_id ? (int) $e->ref_user_id : null,
                    'payment_id' => $e->payment_id ? (int) $e->payment_id : null,
                    'created_at' => (string) $e->created_at,
                ];
            }, $events ?: []),
        ]);
    }

    public function route_referrals_me() {
        global $wpdb;
        $user_id = get_current_user_id();
        $code = Class_Credit_Manager::ensure_code($user_id);
        if (null === $code) {
            return self::fail('eligius_db_error', 'Failed to create referral code.', 500);
        }
        $stats = $wpdb->get_row($wpdb->prepare(
            "SELECT COUNT(*) AS total,
                    SUM(CASE WHEN status = 'REWARDED' THEN 1 ELSE 0 END) AS rewarded
               FROM {$wpdb->prefix}eligius_referrals WHERE inviter_id = %d",
            $user_id
        ));
        return self::ok([
            'code'            => $code,
            'total_invited'   => (int) ($stats->total ?? 0),
            'rewarded_count'   => (int) ($stats->rewarded ?? 0),
            'inviter_reward'  => Class_Credit_Manager::REFERRAL_INVITER_REWARD,
            'invitee_reward'  => Class_Credit_Manager::REFERRAL_INVITEE_REWARD,
        ]);
    }

    public function route_referrals_bind(\WP_REST_Request $request) {
        $exceeded = self::rate_limit_or_fail([
            ['referral_bind_user', (string) get_current_user_id(), 10, 3600],
        ]);
        if (null !== $exceeded) {
            return $exceeded;
        }
        $code = (string) $request->get_param('code');
        $result = Class_Credit_Manager::bind(get_current_user_id(), $code);
        if (is_wp_error($result)) {
            return self::fail_wp_error($result);
        }
        return self::ok(['inviter_id' => $result], 201);
    }
}
