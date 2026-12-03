<?php
/**
 * Users management page (doc 01 §2.1 admin/class-users-admin.php).
 * P9.2.2 admin cleanup: per-user subscription + purchase info with links to
 * the licenses page filtered by user, and payer/paid amount surfaced.
 */

namespace Eligius_Sub\Admin;

defined('ABSPATH') || exit;

use Eligius_Sub\Core\Class_UTC_Time;

class Class_Users_Admin {

    public static function render() {
        global $wpdb;

        if (!current_user_can('manage_options')) {
            wp_die('دسترسی کافی ندارید.');
        }

        $search   = isset($_GET['s']) ? sanitize_text_field(wp_unslash($_GET['s'])) : '';
        $page     = isset($_GET['paged']) ? max(1, (int) $_GET['paged']) : 1;
        $per_page = 30;
        $offset   = ($page - 1) * $per_page;

        $users_table  = $wpdb->users;
        $lic_table    = $wpdb->prefix . 'eligius_licenses';
        $dev_table    = $wpdb->prefix . 'eligius_devices';
        $pay_table    = $wpdb->prefix . 'eligius_payments';

        $where_sql  = '';
        $where_args = [];
        if ('' !== $search) {
            $where_sql   = 'WHERE (u.user_login LIKE %s OR u.user_email LIKE %s OR u.display_name LIKE %s)';
            $like        = '%' . $wpdb->esc_like($search) . '%';
            $where_args  = [$like, $like, $like];
        }

        $now_mysql = Class_UTC_Time::mysql_utc();
        $sql = "SELECT u.ID, u.user_login, u.user_email, u.display_name, u.user_registered,
                    (SELECT l.status FROM `{$lic_table}` l
                      WHERE l.user_id = u.ID AND l.status IN ('ACTIVE','TRIAL') AND l.expires_at > %s
                      ORDER BY l.expires_at DESC LIMIT 1) AS sub_status,
                    (SELECT l.plan_key FROM `{$lic_table}` l
                      WHERE l.user_id = u.ID AND l.status IN ('ACTIVE','TRIAL') AND l.expires_at > %s
                      ORDER BY l.expires_at DESC LIMIT 1) AS plan_key,
                    (SELECT p.label FROM `{$lic_table}` l
                      LEFT JOIN `{$wpdb->prefix}eligius_plans` p ON p.plan_key = l.plan_key
                      WHERE l.user_id = u.ID AND l.status IN ('ACTIVE','TRIAL') AND l.expires_at > %s
                      ORDER BY l.expires_at DESC LIMIT 1) AS plan_label,
                    (SELECT COUNT(*) FROM `{$dev_table}` d WHERE d.user_id = u.ID) AS devices_count,
                    (SELECT COALESCE(SUM(p2.amount), 0) FROM `{$pay_table}` p2
                      WHERE p2.user_id = u.ID AND p2.status = 'VERIFIED') AS paid_irt
                FROM `{$users_table}` u
                {$where_sql}
                ORDER BY u.ID DESC
                LIMIT %d OFFSET %d";
        $where_args[] = $now_mysql;
        $where_args[] = $now_mysql;
        $where_args[] = $now_mysql;
        $where_args[] = $per_page;
        $where_args[] = $offset;

        $rows = $wpdb->get_results($wpdb->prepare($sql, $where_args));
        ?>
        <div class="wrap eligius-admin" dir="rtl">
            <style>
                .eligius-admin { max-width: 1240px; }
                .eligius-admin h1 { font-size: 22px; color: #1C1330; }
                .eligius-admin .elige-filters { display: flex; gap: 8px; align-items: center; margin: 12px 0; }
                .eligius-admin .elige-filters input, .eligius-admin .elige-filters button { border-radius: 10px; border: 1px solid #DED4F1; padding: 6px 10px; }
                .eligius-admin .elige-filters button.button { background: linear-gradient(135deg,#7E6BFF,#B07CFF); color: #fff; border: 0; font-weight: 600; }
                .eligius-admin table.elige-table { border-collapse: separate; border-spacing: 0; background: #fff;
                    border: 1px solid #DED4F1; border-radius: 14px; overflow: hidden; width: 100%; }
                .eligius-admin table.elige-table th { background: #F2EDFB; color: #2A0763; font-size: 13px; padding: 10px; text-align: right; }
                .eligius-admin table.elige-table td { padding: 9px 10px; font-size: 13px; border-top: 1px solid #EFEAF7; }
                .eligius-admin .elige-user { font-weight: 600; color: #1C1330; }
                .eligius-admin .elige-user small { display: block; color: #7D749B; font-weight: 400; direction: ltr; text-align: right; }
                .eligius-admin .elige-status { display: inline-block; padding: 2px 10px; border-radius: 999px; font-size: 12px; font-weight: 600; color: #fff; }
                .eligius-admin .elige-link { color: #6C3AD9; font-weight: 600; text-decoration: none; }
            </style>

            <h1>کاربران</h1>

            <form method="get" class="elige-filters">
                <input type="hidden" name="page" value="eligius-users" />
                <input type="search" name="s" value="<?php echo esc_attr($search); ?>" placeholder="جستجوی نام کاربری / ایمیل / نام" />
                <button class="button">جستجو</button>
            </form>

            <table class="elige-table">
                <thead>
                    <tr>
                        <th>کاربر</th><th>تاریخ عضویت</th><th>اشتراک</th><th>پلن</th><th>مجموع خرید (تومان)</th><th>دستگاه‌ها</th><th>عملیات</th>
                    </tr>
                </thead>
                <tbody>
                <?php if (empty($rows)) : ?>
                    <tr><td colspan="7">کاربری یافت نشد.</td></tr>
                <?php else : foreach ($rows as $row) : ?>
                    <?php
                    $status = $row->sub_status ?: '—';
                    $color = [
                        'ACTIVE' => '#00a32a',
                        'TRIAL' => '#0073aa',
                    ][$status] ?? '#8c8f94';
                    $plan_display = $row->plan_label ?: ($row->plan_key ?: '—');
                    ?>
                    <tr>
                        <td>
                            <span class="elige-user"><?php echo esc_html($row->user_login); ?><small><?php echo esc_html($row->user_email); ?></small></span>
                        </td>
                        <td><?php echo esc_html($row->user_registered); ?></td>
                        <td><span class="elige-status" style="background:<?php echo esc_attr($color); ?>"><?php echo esc_html($status); ?></span></td>
                        <td><?php echo esc_html($plan_display); ?></td>
                        <td><?php echo esc_html(number_format((int) $row->paid_irt / 10)); ?></td>
                        <td><?php echo esc_html($row->devices_count); ?></td>
                        <td>
                            <a class="elige-link" href="<?php echo esc_url(admin_url('admin.php?page=eligius-licenses&user_id=' . (int) $row->ID)); ?>">
                                لایسنس‌ها
                            </a>
                        </td>
                    </tr>
                <?php endforeach; endif; ?>
                </tbody>
            </table>

            <p>
                صفحه <?php echo esc_html($page); ?>
                <a class="button" href="<?php echo esc_url(add_query_arg('paged', $page + 1)); ?>">»</a>
            </p>
        </div>
        <?php
    }
}
