<?php
/**
 * Licenses management page (doc 01 §2.1 admin/class-licenses-admin.php).
 * P9.2.2 admin cleanup: user-friendly table — real user (login/email),
 * plan label + key, volume used/quota, colored status, device label.
 * Actions: a "⋮" menu opens a modal for extend / revoke (revoke asks for
 * confirmation — owner directive: every impactful action asks first).
 */

namespace Eligius_Sub\Admin;

defined('ABSPATH') || exit;

use Eligius_Sub\Core\Class_License_Repository;

class Class_Licenses_Admin {

    public static function render() {
        if (!current_user_can('manage_options')) {
            wp_die('دسترسی کافی ندارید.');
        }

        $filters = [
            'user_id'  => isset($_GET['user_id']) ? (int) $_GET['user_id'] : 0,
            'status'   => isset($_GET['status']) ? sanitize_key($_GET['status']) : '',
            'plan_key' => isset($_GET['plan_key']) ? sanitize_key($_GET['plan_key']) : '',
        ];
        $page    = isset($_GET['paged']) ? max(1, (int) $_GET['paged']) : 1;
        $rows    = Class_License_Repository::admin_list($filters, $page, 20);

        $msg = isset($_GET['eligius_msg']) ? sanitize_text_field(wp_unslash($_GET['eligius_msg'])) : '';
        $status_color = [
            'ACTIVE'          => '#00a32a',
            'TRIAL'           => '#0073aa',
            'EXPIRED'         => '#dba617',
            'REVOKED'         => '#d63638',
            'PENDING_PAYMENT' => '#8c8f94',
        ];
        ?>
        <div class="wrap eligius-admin" dir="rtl">
            <style>
                .eligius-admin { max-width: 1240px; }
                .eligius-admin h1 { font-size: 22px; color: #1C1330; }
                .eligius-admin .elige-filters { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; margin: 12px 0; }
                .eligius-admin .elige-filters input, .eligius-admin .elige-filters select, .eligius-admin .elige-filters button {
                    border-radius: 10px; border: 1px solid #DED4F1; padding: 6px 10px; }
                .eligius-admin .elige-filters button.button { background: linear-gradient(135deg,#7E6BFF,#B07CFF); color: #fff; border: 0; font-weight: 600; }
                .eligius-admin table.elige-table { border-collapse: separate; border-spacing: 0; background: #fff;
                    border: 1px solid #DED4F1; border-radius: 14px; width: 100%; }
                /* no overflow:hidden here — it clips the floating ⋮ menu.
                   rounded corners are applied directly to the header cells */
                .eligius-admin table.elige-table thead th:first-child { border-top-right-radius: 13px; }
                .eligius-admin table.elige-table thead th:last-child { border-top-left-radius: 13px; }
                .eligius-admin table.elige-table th { background: #F2EDFB; color: #2A0763; font-size: 13px; padding: 10px; text-align: right; }
                .eligius-admin table.elige-table td { padding: 9px 10px; font-size: 13px; border-top: 1px solid #EFEAF7; vertical-align: middle; }
                .eligius-admin .elige-user { font-weight: 600; color: #1C1330; }
                .eligius-admin .elige-user small { display: block; color: #7D749B; font-weight: 400; direction: ltr; text-align: right; }
                .eligius-admin .elige-status { display: inline-block; padding: 2px 10px; border-radius: 999px; font-size: 12px; font-weight: 600; color: #fff; }
                .eligius-admin .elige-vol { white-space: nowrap; }

                /* ── actions menu (⋮) ── */
                .elige-menu { position: relative; display: inline-block; }
                .elige-menu-btn { background: #F2EDFB; border: 1px solid #DED4F1; border-radius: 10px;
                    width: 34px; height: 34px; cursor: pointer; font-size: 17px; line-height: 1; color: #2A0763; }
                .elige-menu-btn:hover { background: #EADCFF; }
                .elige-menu-drop { position: absolute; inset-inline-start: 0; top: 40px; z-index: 999;
                    background: #fff; border: 1px solid #DED4F1; border-radius: 12px; box-shadow: 0 10px 30px rgba(42,7,99,.14);
                    min-width: 180px; padding: 6px; display: flex; flex-direction: column; gap: 4px; }
                .elige-menu-drop[hidden] { display: none; }   /* keep hidden attr working against display:flex */
                .elige-menu-drop button { border: 0; background: none; text-align: right; padding: 8px 10px;
                    border-radius: 8px; cursor: pointer; font-size: 13px; color: #1C1330; display: flex; align-items: center; gap: 8px; }
                .elige-menu-drop button:hover { background: #F2EDFB; }
                .elige-menu-drop button.danger { color: #d63638; }
                .elige-menu-drop button.danger:hover { background: #FDE8E8; }

                /* ── modals ── */
                .elige-dialog { border: 0; border-radius: 18px; padding: 0; max-width: 460px; width: 92vw;
                    box-shadow: 0 24px 60px rgba(13,10,26,.35); background: #F7F4FC; }
                .elige-dialog::backdrop { background: rgba(13,10,26,.55); }
                .elige-dialog-head { display: flex; justify-content: space-between; align-items: center;
                    padding: 14px 18px; background: linear-gradient(135deg,#7E6BFF,#B07CFF);
                    border-radius: 18px 18px 0 0; }
                .elige-dialog-head h2 { margin: 0; font-size: 16px; color: #fff; }
                .elige-dialog-head .elige-x { background: rgba(255,255,255,.2); border: 0; color: #fff;
                    width: 28px; height: 28px; border-radius: 8px; cursor: pointer; }
                .elige-dialog-body { padding: 18px 20px 4px; }
                .elige-dialog-body label { display: block; font-size: 13px; font-weight: 600; color: #2A0763; margin-bottom: 6px; }
                .elige-dialog-body input, .elige-dialog-body textarea { width: 100%; box-sizing: border-box;
                    border: 1px solid #DED4F1; border-radius: 10px; padding: 8px 10px; font-size: 14px; background: #fff; }
                .elige-dialog-body .elige-hint { font-size: 12px; color: #7D749B; margin: 6px 0 0; }
                .elige-dialog-foot { display: flex; justify-content: flex-end; gap: 8px; padding: 14px 20px 18px; }
                .elige-dialog-foot .button { border-radius: 10px; }
                .elige-dialog-foot .button-danger { background: #d63638; border-color: #d63638; color: #fff; }
                .elige-dialog-foot .button-primary { background: linear-gradient(135deg,#7E6BFF,#B07CFF); border: 0; color: #fff; font-weight: 600; }
            </style>

            <h1>لایسنس‌ها</h1>
            <?php if ('license_revoked' === $msg) : ?>
                <div class="notice notice-success"><p>لایسنس لغو شد.</p></div>
            <?php elseif ('license_extended' === $msg) : ?>
                <div class="notice notice-success"><p>لایسنس تمدید شد.</p></div>
            <?php elseif ('' !== $msg) : ?>
                <div class="notice notice-error"><p><?php echo esc_html($msg); ?></p></div>
            <?php endif; ?>

            <form method="get" class="elige-filters">
                <input type="hidden" name="page" value="eligius-licenses" />
                <input type="number" name="user_id" placeholder="شناسه کاربر" value="<?php echo esc_attr($filters['user_id'] ?: ''); ?>" min="0" style="width:110px;" />
                <select name="status">
                    <option value="">— وضعیت —</option>
                    <?php foreach (['ACTIVE', 'TRIAL', 'EXPIRED', 'REVOKED', 'PENDING_PAYMENT'] as $status) : ?>
                        <option value="<?php echo esc_attr($status); ?>" <?php selected($filters['status'], $status); ?>><?php echo esc_html($status); ?></option>
                    <?php endforeach; ?>
                </select>
                <input type="text" name="plan_key" placeholder="کلید پلن" value="<?php echo esc_attr($filters['plan_key']); ?>" />
                <button class="button">فیلتر</button>
            </form>

            <table class="elige-table">
                <thead>
                    <tr>
                        <th>کاربر</th><th>پلن</th><th>وضعیت</th><th>شروع</th><th>انقضا</th><th>حجم مصرفی / سقف</th><th>دستگاه</th><th>منبع</th><th>عملیات</th>
                    </tr>
                </thead>
                <tbody>
                <?php if (empty($rows)) : ?>
                    <tr><td colspan="9">لایسنسی یافت نشد.</td></tr>
                <?php else : foreach ($rows as $row) : ?>
                    <?php
                    $user_display = $row->user_login ?: ('#' . $row->user_id);
                    $user_sub     = $row->user_email ?: '';
                    $plan_display = $row->plan_label ?: $row->plan_key;
                    $vol_text     = '—';
                    if (null !== $row->plan_volume_gb && (int) $row->plan_volume_gb > 0) {
                        $used_gb = round((int) $row->used_bytes / 1073741824, 2);
                        $total_gb = (int) $row->plan_volume_gb;
                        $vol_text = $used_gb . ' / ' . $total_gb . ' گیگ'
                            . ((float) $used_gb >= $total_gb ? ' <span style="color:#d63638">(تمام شده)</span>' : '');
                    } elseif ($row->used_bytes > 0) {
                        $vol_text = round((int) $row->used_bytes / 1073741824, 2) . ' گیگ';
                    }
                    $color = $status_color[$row->status] ?? '#8c8f94';
                    $menu_data = wp_json_encode([
                        'id'    => (int) $row->id,
                        'user'  => $user_display,
                        'plan'  => $plan_display,
                        'status'=> $row->status,
                    ]);
                    ?>
                    <tr>
                        <td>
                            <span class="elige-user"><?php echo esc_html($user_display); ?><small><?php echo esc_html($user_sub); ?></small></span>
                        </td>
                        <td>
                            <?php echo esc_html($plan_display); ?>
                            <small style="display:block;color:#7D749B;direction:ltr;text-align:right;"><?php echo esc_html($row->plan_key); ?></small>
                        </td>
                        <td><span class="elige-status" style="background:<?php echo esc_attr($color); ?>"><?php echo esc_html($row->status); ?></span></td>
                        <td><?php echo esc_html($row->started_at); ?></td>
                        <td><?php echo esc_html($row->expires_at); ?></td>
                        <td class="elige-vol"><?php echo $vol_text; // escaped above ?></td>
                        <td><?php echo esc_html($row->device_label ?: ($row->device_id ?: '—')); ?></td>
                        <td><?php echo esc_html($row->source); ?></td>
                        <td>
                            <div class="elige-menu" data-license="<?php echo esc_attr($menu_data); ?>">
                                <button type="button" class="elige-menu-btn" aria-label="عملیات" title="عملیات">⋮</button>
                                <div class="elige-menu-drop" hidden>
                                    <button type="button" class="elige-act" data-action="extend">＋ تمدید لایسنس…</button>
                                    <button type="button" class="elige-act danger" data-action="revoke">✕ لغو لایسنس…</button>
                                </div>
                            </div>
                        </td>
                    </tr>
                <?php endforeach; endif; ?>
                </tbody>
            </table>

            <p>
                <?php if ($page > 1) : ?>
                    <a class="button" href="<?php echo esc_url(add_query_arg('paged', $page - 1)); ?>">«</a>
                <?php endif; ?>
                صفحه <?php echo esc_html($page); ?>
                <a class="button" href="<?php echo esc_url(add_query_arg('paged', $page + 1)); ?>">»</a>
            </p>

            <!-- ── Extend modal ── -->
            <dialog id="elige-extend-modal" class="elige-dialog">
                <form method="post" action="<?php echo esc_url(admin_url('admin-post.php')); ?>">
                    <input type="hidden" name="action" value="eligius_sub_extend_license" />
                    <?php wp_nonce_field('eligius_sub_admin_action'); ?>
                    <input type="hidden" name="license_id" id="elige-extend-id" value="0" />
                    <div class="elige-dialog-head">
                        <h2>تمدید لایسنس</h2>
                        <button type="button" class="elige-x" data-close>✕</button>
                    </div>
                    <div class="elige-dialog-body">
                        <p class="elige-hint" id="elige-extend-info" style="margin-top:0;"></p>
                        <label for="elige-extend-days">تعداد روز اضافه‌شونده</label>
                        <input type="number" name="days" id="elige-extend-days" min="1" max="3650" value="30" />
                        <label for="elige-extend-reason" style="margin-top:12px;">دلیل (برای ثبت در لاگ)</label>
                        <input type="text" name="reason" id="elige-extend-reason" placeholder="مثلاً: هدیه، جبران خطا، توافق" />
                    </div>
                    <div class="elige-dialog-foot">
                        <button type="button" class="button" data-close>انصراف</button>
                        <button type="submit" class="button button-primary">تمدید کن</button>
                    </div>
                </form>
            </dialog>

            <!-- ── Revoke modal (asks first — owner directive) ── -->
            <dialog id="elige-revoke-modal" class="elige-dialog">
                <form method="post" action="<?php echo esc_url(admin_url('admin-post.php')); ?>">
                    <input type="hidden" name="action" value="eligius_sub_revoke_license" />
                    <?php wp_nonce_field('eligius_sub_admin_action'); ?>
                    <input type="hidden" name="license_id" id="elige-revoke-id" value="0" />
                    <div class="elige-dialog-head">
                        <h2>لغو لایسنس</h2>
                        <button type="button" class="elige-x" data-close>✕</button>
                    </div>
                    <div class="elige-dialog-body">
                        <p id="elige-revoke-info" style="margin-top:0;color:#1C1330;font-weight:600;"></p>
                        <p style="color:#d63638;font-size:13px;">⚠ این لایسنس بلافاصله باطل می‌شود و دسترسی کاربر به VPN قطع خواهد شد. از انجام این کار مطمئن هستید؟</p>
                        <label for="elige-revoke-reason" style="margin-top:12px;">دلیل لغو</label>
                        <input type="text" name="reason" id="elige-revoke-reason" placeholder="مثلاً: تخلف، کلاهبرداری، بنا به درخواست" />
                    </div>
                    <div class="elige-dialog-foot">
                        <button type="button" class="button" data-close>انصراف</button>
                        <button type="submit" class="button button-danger">بله، لغو کن</button>
                    </div>
                </form>
            </dialog>

            <script>
            (function () {
                var menus = document.querySelectorAll('.elige-menu');
                var extendModal = document.getElementById('elige-extend-modal');
                var revokeModal = document.getElementById('elige-revoke-modal');

                // Close all open menus.
                function closeMenus() {
                    document.querySelectorAll('.elige-menu-drop').forEach(function (d) { d.hidden = true; });
                }
                document.addEventListener('click', function (e) {
                    if (!e.target.closest('.elige-menu')) closeMenus();
                });

                menus.forEach(function (menu) {
                    var btn = menu.querySelector('.elige-menu-btn');
                    var drop = menu.querySelector('.elige-menu-drop');
                    btn.addEventListener('click', function (e) {
                        e.stopPropagation();
                        closeMenus();
                        drop.hidden = !drop.hidden;
                        if (!drop.hidden) {
                            var row = btn.closest('tr');
                            var cell = row.querySelector('.elige-menu');
                            var data = { id: JSON.parse(cell.getAttribute('data-license') || '{}').id,
                                         user: row.querySelector('.elige-user').innerText.trim(),
                                         plan: row.querySelector('td:nth-child(2)').innerText.trim() };
                            cell.setAttribute('data-license', JSON.stringify(data));
                        }
                    });
                    drop.querySelectorAll('.elige-act').forEach(function (act) {
                        act.addEventListener('click', function () {
                            drop.hidden = true;
                            var data = JSON.parse(menu.getAttribute('data-license') || '{}');
                            var info = data.user + ' — ' + data.plan + ' (#' + data.id + ')';
                            if (act.getAttribute('data-action') === 'extend') {
                                document.getElementById('elige-extend-id').value = data.id;
                                document.getElementById('elige-extend-info').innerText = info;
                                if (extendModal.showModal) extendModal.showModal();
                            } else {
                                document.getElementById('elige-revoke-id').value = data.id;
                                document.getElementById('elige-revoke-info').innerText = info;
                                if (revokeModal.showModal) revokeModal.showModal();
                            }
                        });
                    });
                });

                document.querySelectorAll('[data-close]').forEach(function (b) {
                    b.addEventListener('click', function () {
                        var d = b.closest('dialog');
                        if (d) d.close();
                    });
                });
            })();
            </script>
        </div>
        <?php
    }
}
