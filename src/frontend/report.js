const report = window.EDBO_REPORT;
    const analytics = report.summary.analytics || {};
    const facets = report.facets || {
        institutions: [],
        specialities: [],
        studyForms: [],
        signatures: [],
        offerCodes: []
    };
    const pageSize = 50;
    const mergeThreshold = 85;
    const peopleById = new Map(
        report.people.map(person => [person.id, person])
    );
    let page = 1;
    let mergeSimilar = false;
    let displayedPeople = [...report.people];
    let mergedStats = null;
    let filtered = [...displayedPeople];

    const format = value =>
        new Intl.NumberFormat('uk-UA')
            .format(value ?? 0);

    const formatAverage = value =>
        new Intl.NumberFormat(
            'uk-UA',
            {maximumFractionDigits: 2}
        ).format(value ?? 0);

    const escapeHtml = value =>
        String(value ?? '')
            .replaceAll('&', '&amp;')
            .replaceAll('<', '&lt;')
            .replaceAll('>', '&gt;')
            .replaceAll('"', '&quot;')
            .replaceAll("'", '&#039;');

    document.querySelector('#generated').textContent =
        'Створено: '
        + new Date(
            report.summary.generatedAt
        ).toLocaleString('uk-UA');

    function uniqueValues(values) {
        return [...new Set(values)];
    }

    function ukrainianPlural(
        value,
        one,
        few,
        many
    ) {
        const lastTwo = value % 100;
        const last = value % 10;

        if (lastTwo >= 11 && lastTwo <= 14) {
            return many;
        }

        if (last === 1) return one;
        if (last >= 2 && last <= 4) return few;
        return many;
    }

    function formatProfiles(value) {
        return `${format(value)} ${ukrainianPlural(
            value,
            'профіль',
            'профілі',
            'профілів'
        )}`;
    }

    function dailyChange(values, index) {
        if (index === 0) {
            return {
                css: 'flat',
                html: 'baseline',
                text: 'first day in the displayed range'
            };
        }
        const current = Number(values[index]) || 0;
        const previous = Number(values[index - 1]) || 0;
        const difference = current - previous;
        if (difference === 0) {
            return {css: 'flat', html: '&rarr; 0.0%', text: 'no change'};
        }
        if (previous === 0) {
            return {
                css: difference > 0 ? 'up' : 'down',
                html: difference > 0 ? '&uarr; new' : '&darr; to zero',
                text: difference > 0 ? 'new activity after zero' : 'decreased to zero'
            };
        }
        const percent = Math.abs(difference) / previous * 100;
        const up = difference > 0;
        return {
            css: up ? 'up' : 'down',
            html: `${up ? '&uarr;' : '&darr;'} ${percent.toFixed(1)}%`,
            text: `${up ? '+' : '-'}${percent.toFixed(1)}% versus the preceding day`
        };
    }

    function dailyBarChart(
        rows,
        key,
        title,
        subtitle,
        tone,
        includeExportActions = false
    ) {
        const values = rows.map(day => Number(
            day[key] || 0
        ));
        const maximum = Math.max(...values, 1);

        return `
            <section class="chart-card daily-chart ${tone}">
                <div class="chart-title">${title}</div>
                <div class="chart-subtitle">
                    ${subtitle}; максимум: ${format(maximum)}
                </div>
                ${includeExportActions ? presentationChartActions(`daily-${key}`) : ''}
                <div class="chart-scroll">
                    <div class="chart-bars"
                         style="--bar-count:${rows.length}">
                        ${rows.map((day, index) => {
                            const value = values[index];
                            const height = Math.max(
                                0,
                                Math.round(value / maximum * 100)
                            );
                            const change = dailyChange(values, index);
                            const date = String(
                                day.date || ''
                            );
                            const shortDate = date.length === 10
                                ? `${date.slice(8, 10)}.${
                                    date.slice(5, 7)
                                }`
                                : date;
                            const tooltip = `${date}: ${format(value)}; ${change.text}`;

                            return `
                                <div class="chart-column">
                                    <div class="chart-value">
                                        ${format(value)}
                                    </div>
                                    <div class="chart-change ${change.css}">
                                        ${change.html}
                                    </div>
                                    <div class="chart-track">
                                        <div class="chart-bar"
                                             style="--bar-height:${height}%"
                                             title="${escapeHtml(tooltip)}"></div>
                                    </div>
                                    <div class="chart-date">
                                        ${escapeHtml(shortDate)}
                                    </div>
                                </div>
                            `;
                        }).join('')}
                    </div>
                </div>
            </section>
        `;
    }
    function dailyChartsMarkup(rows, includeExportActions = false) {
        return `
            <div class="chart-grid">
                ${dailyBarChart(
                    rows,
                    'uniqueIdentities',
                    'Унікальні люди',
                    'Оцінка ПІБ + набір балів',
                    'people',
                    includeExportActions
                )}
                ${dailyBarChart(
                    rows,
                    'applications',
                    'Заяв уперше помічено',
                    'Усі записи, включно з неповними',
                    'applications',
                    includeExportActions
                )}
            </div>
        `;
    }

    function priorityChart(rows) {
        const values = rows.map(row => Number(
            row.people || 0
        ));
        const maximum = Math.max(...values, 1);

        return `
            <section class="chart-card priorities">
                <div class="chart-title">
                    Люди за пріоритетами
                </div>
                <div class="chart-subtitle">
                    Людина врахована один раз у межах кожного
                    пріоритету; максимум: ${format(maximum)}
                </div>
                <div class="chart-scroll">
                    <div class="chart-bars"
                         style="--bar-count:${rows.length}">
                        ${rows.map((row, index) => {
                            const value = values[index];
                            const height = Math.max(
                                0,
                                Math.round(value / maximum * 100)
                            );
                            const priority = Number(
                                row.priority || 0
                            );

                            return `
                                <div class="chart-column">
                                    <div class="chart-value">
                                        ${format(value)}
                                    </div>
                                    <div class="chart-track">
                                        <div class="chart-bar"
                                             style="--bar-height:${
                                                 height
                                             }%"
                                             title="${escapeHtml(
                                                 `Пріоритет ${priority}: ${format(
                                                     value
                                                 )} людей`
                                             )}"></div>
                                    </div>
                                    <div class="chart-date">
                                        Пріоритет ${priority}
                                    </div>
                                </div>
                            `;
                        }).join('')}
                    </div>
                </div>
            </section>
        `;
    }

    function presentationChartActions(chartId) {
        return `<div class="presentation-chart-actions" aria-label="Chart export">
            <button type="button" data-presentation-chart="${chartId}" data-presentation-chart-format="svg">SVG</button>
            <button type="button" data-presentation-chart="${chartId}" data-presentation-chart-format="png">PNG</button>
        </div>`;
    }

    function presentationDailyRows() {
        const rows = Array.isArray(report.summary?.dailyFirstSeen)
            ? report.summary.dailyFirstSeen : [];
        return mergeSimilar && mergedStats
            ? mergedDailyRows(displayedPeople)
            : rows;
    }

    function presentationPayload() {
        const summary = report.summary || {};
        return {
            schemaVersion: 1,
            exportedAt: new Date().toISOString(),
            scope: 'presentation-data',
            identityMode: mergeSimilar && mergedStats
                ? 'merged-similar-profiles' : 'exact-identity',
            summary: {
                people: mergeSimilar && mergedStats
                    ? mergedStats.uniqueNames : summary.exactIdentities,
                applications: Number(summary.applications) || 0,
                completedOffers: Number(summary.completedOffers) || 0,
                institutions: Number(summary.institutions) || 0
            },
            dailyFirstSeen: presentationDailyRows(),
            priorityStats: priorityRows()
        };
    }

    function downloadPresentationJson() {
        downloadBlob(new Blob([
            JSON.stringify(exportValue(presentationPayload()), null, 2)
        ], {type: 'application/json;charset=utf-8'}), 'presentation-data.json');
    }

    function downloadPresentationText() {
        const payload = presentationPayload();
        const lines = [
            'Presentation data — admission campaign',
            `Created: ${payload.exportedAt}`,
            `Identity mode: ${payload.identityMode}`,
            '',
            `People: ${format(payload.summary.people)}`,
            `Applications: ${format(payload.summary.applications)}`,
            `Processed offers: ${format(payload.summary.completedOffers)}`,
            `Institutions: ${format(payload.summary.institutions)}`
        ];
        downloadBlob(new Blob([lines.join('\r\n')], {
            type: 'text/plain;charset=utf-8'
        }), 'presentation-summary.txt');
    }

    function presentationChartDefinition(chartId) {
        const dailyRows = presentationDailyRows();
        const configurations = {
            'daily-uniqueIdentities': {
                title: 'Unique people by day',
                subtitle: 'Name and exact score set',
                labels: dailyRows.map(row => String(row.date || '')),
                values: dailyRows.map(row => Number(row.uniqueIdentities) || 0)
            },
            'daily-applications': {
                title: 'First observed applications by day',
                subtitle: 'All records, including incomplete entries',
                labels: dailyRows.map(row => String(row.date || '')),
                values: dailyRows.map(row => Number(row.applications) || 0)
            }
        };
        if (configurations[chartId]) return configurations[chartId];
        if (chartId !== 'priorities') return null;
        const rows = priorityRows();
        return {
            title: 'People by priority',
            subtitle: 'Each person counted once within each priority',
            labels: rows.map(row => `Priority ${row.priority}`),
            values: rows.map(row => Number(row.people) || 0)
        };
    }

    function presentationChartSvg(definition) {
        const width = 1440;
        const height = 760;
        const left = 84;
        const right = 48;
        const top = 104;
        const bottom = 132;
        const chartWidth = width - left - right;
        const chartHeight = height - top - bottom;
        const values = definition.values.length ? definition.values : [0];
        const maximum = Math.max(...values, 1);
        const step = chartWidth / values.length;
        const barWidth = Math.max(14, Math.min(72, step * .68));
        const grid = [0, .25, .5, .75, 1].map(ratio => {
            const y = top + chartHeight * (1 - ratio);
            return `<line x1="${left}" y1="${y}" x2="${width - right}" y2="${y}" stroke="#27445f" stroke-width="1"/>`;
        }).join('');
        const bars = values.map((value, index) => {
            const barHeight = Math.round(value / maximum * chartHeight);
            const x = left + step * index + (step - barWidth) / 2;
            const y = top + chartHeight - barHeight;
            const label = definition.labels[index] || '';
            const shortLabel = label.length > 16 ? `${label.slice(0, 15)}…` : label;
            return `<g><rect x="${x}" y="${y}" width="${barWidth}" height="${barHeight}" rx="7" fill="#58b8ff"/>
                <text x="${x + barWidth / 2}" y="${Math.max(top + 18, y - 10)}" fill="#f1f7ff" font-size="18" font-weight="700" text-anchor="middle">${escapeHtml(format(value))}</text>
                <text x="${x + barWidth / 2}" y="${top + chartHeight + 30}" fill="#b8c8dc" font-size="15" text-anchor="middle">${escapeHtml(shortLabel)}</text></g>`;
        }).join('');
        return `<svg xmlns="http://www.w3.org/2000/svg" width="${width}" height="${height}" viewBox="0 0 ${width} ${height}" role="img" aria-label="${escapeHtml(definition.title)}">
            <rect width="100%" height="100%" fill="#081321"/>
            <text x="${left}" y="48" fill="#f1f7ff" font-family="Arial, sans-serif" font-size="32" font-weight="700">${escapeHtml(definition.title)}</text>
            <text x="${left}" y="76" fill="#b8c8dc" font-family="Arial, sans-serif" font-size="18">${escapeHtml(definition.subtitle)}</text>
            <g font-family="Arial, sans-serif">${grid}${bars}</g>
        </svg>`;
    }

    function exportPresentationChart(chartId, formatName) {
        const definition = presentationChartDefinition(chartId);
        if (!definition) return;
        const holder = document.createElement('template');
        holder.innerHTML = presentationChartSvg(definition).trim();
        const svg = holder.content.firstElementChild;
        if (formatName === 'png') exportSvgPng(definition.title, svg);
        else exportSvg(definition.title, svg);
    }

    function overviewCard(value, label, note) {
        return `
            <article class="overview-card">
                <div class="overview-value">${format(
                    value
                )}</div>
                <div class="overview-label">${label}</div>
                <div class="overview-note">${note}</div>
            </article>
        `;
    }

    function renderPresentation() {
        const summary = report.summary || {};
        const sourceRows = Array.isArray(
            summary.dailyFirstSeen
        ) ? summary.dailyFirstSeen : [];
        const peopleCount = mergeSimilar && mergedStats
            ? mergedStats.uniqueNames
            : summary.exactIdentities;
        const rows = mergeSimilar && mergedStats
            ? mergedDailyRows(displayedPeople)
            : sourceRows;
        const container = document.querySelector(
            '#presentationBody'
        );

        container.innerHTML = `
            <section class="presentation-intro">
                <div class="presentation-kicker">
                    Вступна кампанія
                </div>
                <h2>Ключові цифри</h2>
                <p>
                    Підсумок даних, завантажених до звіту.
                    Оцінка людей використовує ПІБ і точний
                    набір балів: різні бали рахуються як
                    різні люди.
                </p>
                <div class="presentation-export-actions" aria-label="Presentation data export">
                    <span>Export:</span>
                    <button type="button" data-presentation-export="json">JSON</button>
                    <button type="button" data-presentation-export="daily-csv">CSV by day</button>
                    <button type="button" data-presentation-export="priority-csv">CSV by priority</button>
                    <button type="button" data-presentation-export="txt">TXT summary</button>
                </div>
            </section>

            <section class="overview-grid">
                ${overviewCard(
                    peopleCount,
                    'Людей',
                    'ПІБ + точний набір балів'
                )}
                ${overviewCard(
                    summary.applications,
                    'Заяв',
                    'Усі заявки у базі'
                )}
                ${overviewCard(
                    summary.completedOffers,
                    'Опрацьованих конкурсних пропозицій',
                    'Усі пропозиції зі статусом DONE, включно без заяв'
                )}
                ${overviewCard(
                    summary.institutions,
                    'Закладів освіти',
                    'З пропозиціями у базі'
                )}
            </section>
            <h3 class="presentation-section-title">
                Динаміка за днями
            </h3>
            <p class="muted">
                Дата означає першу фіксацію у вихідній
                вигрузці, а не офіційний момент подання.
            </p>
            ${rows.length
                ? dailyChartsMarkup(rows, true)
                : `<p class="muted">
                    Дані за днями відсутні.
                </p>`}
        `;
    }

    function renderDailyStats() {
        const rows = Array.isArray(
            report.summary.dailyFirstSeen
        ) ? report.summary.dailyFirstSeen : [];
        const container = document.querySelector(
            '#dailyStatsBody'
        );
        const warning = `
            <div class="notice">
                <strong>Це не офіційний час подання заяви.</strong>
                Показано дату, коли заяву вперше помітив
                автор вихідної вигрузки. Заяву могли подати
                раніше, а значення часу іноді містить лише
                годину.
            </div>
        `;

        if (!rows.length) {
            container.innerHTML = `${warning}
                <p class="muted">
                    У цій SQLite-базі ще немає даних
                    <code>first_seen_date</code>. Повторно
                    імпортуйте Parquet-файли, щоб заповнити
                    статистику.
                </p>`;
            return;
        }

        container.innerHTML = `${warning}
            <p class="muted">
                «Унікальні люди» — обережна оцінка за
                нормалізованим ПІБ і точним набором балів.
                Вона не є офіційним підтвердженням особи.
                Кількість заяв включає також неповні записи,
                які не можна врахувати як унікальних людей.
            </p>
            ${dailyChartsMarkup(rows)}
            <div class="table-wrap">
                <table class="daily-table">
                    <thead>
                        <tr>
                            <th>Дата</th>
                            <th>Унікальні люди</th>
                            <th>Унікальні ПІБ</th>
                            <th>Заяв уперше помічено</th>
                        </tr>
                    </thead>
                    <tbody>
                        ${rows.map(day => `
                            <tr>
                                <td>${escapeHtml(day.date)}</td>
                                <td>${format(
                                    day.uniqueIdentities
                                )}</td>
                                <td>${format(
                                    day.uniqueNames
                                )}</td>
                                <td>${format(
                                    day.applications
                                )}</td>
                            </tr>
                        `).join('')}
                    </tbody>
                </table>
            </div>`;
    }

    function priorityRows() {
        if (!mergeSimilar || !mergedStats) {
            return Array.isArray(
                report.summary.priorityStats
            ) ? report.summary.priorityStats : [];
        }

        const peopleByPriority = new Map();

        for (const person of displayedPeople) {
            for (const priority of uniqueValues(
                person.priorities || []
            )) {
                const value = Number(priority);

                if (value > 0) {
                    peopleByPriority.set(
                        value,
                        (peopleByPriority.get(value) || 0) + 1
                    );
                }
            }
        }

        return [...peopleByPriority.entries()]
            .sort(([left], [right]) => left - right)
            .map(([priority, people]) => ({
                priority,
                people
            }));
    }

    function renderPriorityStats() {
        const rows = priorityRows();
        const container = document.querySelector(
            '#priorityStatsBody'
        );

        if (!rows.length) {
            container.innerHTML = `
                <p class="muted">
                    У цій SQLite-базі немає заяв із зазначеним
                    пріоритетом і повною ознакою людини.
                </p>`;
            return;
        }

        container.innerHTML = `
            <p class="muted">
                Людина враховується лише один раз для кожного
                номера пріоритету. Тому одна людина може бути
                присутня у кількох стовпчиках.
            </p>
            <div class="chart-grid">
                ${priorityChart(rows)}
            </div>
            <div class="table-wrap">
                <table class="daily-table">
                    <thead>
                        <tr>
                            <th>Пріоритет</th>
                            <th>Людей</th>
                        </tr>
                    </thead>
                    <tbody>
                        ${rows.map(row => `
                            <tr>
                                <td>${format(row.priority)}</td>
                                <td>${format(row.people)}</td>
                            </tr>
                        `).join('')}
                    </tbody>
                </table>
            </div>`;
    }

const analyticsUi = {
    zoom: 100,
    density: 'comfortable',
    fullLabels: false,
    collapsed: new Set(['relationships', 'comparison', 'growth']),
    toolbarCollapsed: false,
    filtersInitialized: false,
    startDate: '',
    endDate: '',
    selectedUniversities: new Set(),
    minimumCompetitionScore: '',
    maximumCompetitionScore: '',
    selectedPriorities: new Set(),
    competitionFocus: '',
    networkResolution: 1,
    networkSeed: 42,
    networkRandomness: 0.01,
    networkEdgeLimit: '1000',
    networkLabelLimit: 45,
    networkSizeMetric: 'strength',
    networkLayout: 'force',
    networkPalette: 'ocean',
    networkCustomColor: '#55b5fa',
    networkLegendCollapsed: false,
    maximizedCard: ''
};
let allUniversityNetworkObserver = null;
let allUniversityNetworkVisibilityObserver = null;
let allUniversityNetworkRenderer = null;
let universityCompetitionIndexes = new WeakMap();
let activeAnalyticsView = null;

function analyticsCard(title, subtitle, content, wide) {
    const safeTitle = escapeHtml(title);
    const safeSubtitle = escapeHtml(subtitle);
    return `
        <section class="analytics-card ${wide ? 'wide' : ''}"
                 data-card-title="${safeTitle}">
            <div class="analytics-card-head">
                <div>
                    <h3>${safeTitle}</h3>
                    <p>${safeSubtitle}</p>
                </div>
                <div class="analytics-card-actions" aria-label="Card actions">
                    <button type="button" data-card-action="maximize" title="Open this chart in a full view">Full view</button>
                    <div class="analytics-export">
                        <button type="button" data-card-action="export" aria-expanded="false" title="Export filtered data or the visible chart">Export</button>
                        <div class="analytics-export-menu" data-card-export-menu hidden></div>
                    </div>
                    <button type="button" data-card-action="info" title="Show an explanation">Info</button>
                </div>
            </div>
            <div class="analytics-card-body">${content}</div>
            <div class="analytics-help" hidden>
                ${safeSubtitle} Hover a mark for its exact value. Export always provides JSON; rankings, distributions, tables, and heatmaps also provide CSV; SVG/PNG are available for rendered graphics.
            </div>
        </section>`;
}

function analyticsBars(
        rows,
        valueKey,
        formatter = format,
        ranked = false,
        scrollable = false
) {
    if (!rows.length) {
        return '<p class="muted">No data for this chart.</p>';
    }

    const maximum = Math.max(
        1,
        ...rows.map(row => Number(row[valueKey]) || 0)
    );
    const ranks = ranked ? analyticsRanks(rows.map(row => ({
        label: String(row.label ?? row.priority ?? ''),
        applications: Number(row[valueKey]) || 0
    }))) : null;

    return `<div class="analytics-bars${scrollable ? ' analytics-scroll-list analytics-scroll-ranking' : ''}">${rows.map((row, index) => {
        const value = Number(row[valueKey]) || 0;
        const label = String(
            row.label ?? row.priority ?? ''
        );
        const drilldown = String(row.analyticsDrilldown || '');
        const drilldownKey = String(row.analyticsDrilldownKey ?? '');
        const interactive = Boolean(drilldown);
        const tag = interactive ? 'button' : 'div';
        return `
            <${tag} class="analytics-bar-row${interactive ? ' analytics-bar-button' : ''}"
                 ${interactive ? `type="button" data-analytics-drilldown="${escapeHtml(drilldown)}" data-analytics-key="${escapeHtml(drilldownKey)}"` : ''}
                 title="${escapeHtml(label)}: ${format(value)}${interactive ? ' · Click to view applicants' : ''}">
                <span class="analytics-label">
                    ${ranked ? `<span class="analytics-rank">${ranks.get(label) ?? '&mdash;'}</span>` : ''}
                    <span class="analytics-label-text" data-analytics-full-label="${escapeHtml(label)}">${escapeHtml(shortLabel(label, 52))}</span>
                </span>
                <span class="analytics-track" aria-hidden="true">
                    <span class="analytics-fill"
                          style="width:${value / maximum * 100}%"></span>
                </span>
                <span class="analytics-value">${formatter(value)}</span>
            </${tag}>`;
    }).join('')}</div>`;
}

function heatmapChart(heatmap) {
    const rows = heatmap.rows || [];
    const columns = heatmap.columns || [];
    const cells = new Map((heatmap.cells || []).map(cell => [
        `${cell.row}${cell.column}`,
        Number(cell.applications) || 0
    ]));

    if (!rows.length || !columns.length) {
        return '<p class="muted">No university/speciality intersections.</p>';
    }

    const maximum = Math.max(1, ...cells.values());
    const header = columns.map(column => `
        <span class="heatmap-label heatmap-column-label"
              title="${escapeHtml(column)}" data-analytics-full-label="${escapeHtml(column)}" data-analytics-full-label-limit="38">${escapeHtml(shortLabel(column, 38))}</span>
    `).join('');
    const body = rows.map(row => `
        <span class="heatmap-label heatmap-row-label"
              title="${escapeHtml(row)}" data-analytics-full-label="${escapeHtml(row)}" data-analytics-full-label-limit="48">${escapeHtml(shortLabel(row, 48))}</span>
        ${columns.map(column => {
            const value = cells.get(`${row}${column}`) || 0;
            const alpha = value ? .18 + .78 * value / maximum : .035;
            const label = `${row} × ${column}: ${format(value)} applications`;
            return `<button class="heat-cell"
                style="background:rgba(55,156,237,${alpha})"
                title="${escapeHtml(label)}"
                aria-label="${escapeHtml(label)}">${value ? format(value) : ''}</button>`;
        }).join('')}
    `).join('');
    return `<div class="heatmap-scroll"><div class="heatmap"
        style="grid-template-columns:minmax(240px,300px) repeat(${columns.length}, minmax(62px, 1fr))">
        <span></span>${header}${body}
    </div></div>`;
}
function stackedFunding(rows) {
    if (!rows.length) return '<p class="muted">No funding data.</p>';
    return `<div class="analytics-bars analytics-scroll-list analytics-scroll-funding">${rows.map(row => {
        const budget = Number(row.budget) || 0;
        const contract = Number(row.contract) || 0;
        const total = Math.max(1, budget + contract);
        return `<div class="stacked-row" title="${escapeHtml(row.label)} — budget: ${format(budget)}, contract: ${format(contract)}">
            <span class="analytics-label" data-analytics-full-label="${escapeHtml(row.label)}" data-analytics-full-label-limit="34">${escapeHtml(shortLabel(row.label, 34))}</span>
            <span class="stacked-track"><span class="stacked-budget" style="width:${budget / total * 100}%"></span><span class="stacked-contract" style="width:${contract / total * 100}%"></span></span>
            <span class="analytics-value">${format(budget)} / ${format(contract)}</span>
        </div>`;
    }).join('')}</div><p class="analytics-legend"><span class="legend-budget">■</span> Budget&nbsp;&nbsp;<span class="legend-contract">■</span> Contract</p>`;
}

function treeMap(rows) {
    const items = rows.map((row, index) => ({
        row,
        index,
        applications: Math.max(0, Number(row.applications) || 0)
    })).filter(item => item.applications > 0)
        .sort((left, right) => right.applications - left.applications
            || left.index - right.index);
    if (!items.length) return '<p class="muted">No speciality data.</p>';

    const total = items.reduce((sum, item) => sum + item.applications, 0);
    const compactVisibleCount = 14;
    const fullVisibleCount = 60;
    const compactItems = items.slice(0, compactVisibleCount);
    const fullItems = items.length <= fullVisibleCount
        ? items
        : [
            ...items.slice(0, fullVisibleCount),
            {
                row: {label: `Other (${items.length - fullVisibleCount} specialities)`},
                index: items.length,
                applications: items.slice(fullVisibleCount).reduce(
                    (sum, item) => sum + item.applications,
                    0
                )
            }
        ].sort((left, right) => right.applications - left.applications
            || left.index - right.index);
    function render(itemsToRender, mode) {
        const rectangles = [];
        const canvasWidth = 100;
        const canvasHeight = mode === 'full' ? 40 : 62.5;
        function partition(group, x, y, width, height) {
            if (!group.length) return;
            if (group.length === 1) {
                rectangles.push({
                    ...group[0],
                    x: x / canvasWidth * 100,
                    y: y / canvasHeight * 100,
                    width: width / canvasWidth * 100,
                    height: height / canvasHeight * 100
                });
                return;
            }
            const groupTotal = group.reduce(
                (sum, item) => sum + item.applications,
                0
            );
            let split = 1;
            let firstTotal = group[0].applications;
            let bestDifference = Math.abs(firstTotal - groupTotal / 2);
            let runningTotal = firstTotal;
            for (let index = 1; index < group.length - 1; index++) {
                runningTotal += group[index].applications;
                const difference = Math.abs(runningTotal - groupTotal / 2);
                if (difference < bestDifference) {
                    bestDifference = difference;
                    split = index + 1;
                    firstTotal = runningTotal;
                }
            }
            const first = group.slice(0, split);
            const second = group.slice(split);
            const ratio = firstTotal / groupTotal;
            if (width >= height) {
                const firstWidth = width * ratio;
                partition(first, x, y, firstWidth, height);
                partition(second, x + firstWidth, y, width - firstWidth, height);
            } else {
                const firstHeight = height * ratio;
                partition(first, x, y, width, firstHeight);
                partition(second, x, y + firstHeight, width, height - firstHeight);
            }
        }
        partition(itemsToRender, 0, 0, canvasWidth, canvasHeight);
        const cells = rectangles.map(rectangle => {
            const share = rectangle.applications / total * 100;
            const detailed = mode === 'full'
                ? rectangle.width >= 8 && rectangle.height >= 9
                : rectangle.width >= 16 && rectangle.height >= 12;
            const small = !detailed && (mode === 'full'
                ? rectangle.width >= 4.2 && rectangle.height >= 6
                : rectangle.width >= 9 && rectangle.height >= 8);
            const densityClass = detailed
                ? 'is-detailed'
                : small ? 'is-small' : 'is-tiny';
            const fullLabel = String(rectangle.row.label || '').trim();
            const specialityCode = fullLabel.split(/ +/, 1)[0] || fullLabel;
            const printedLabel = detailed || small
                ? fullLabel
                : specialityCode;
            return `<div class="treemap-cell ${densityClass}"
                 data-treemap-applications="${rectangle.applications}"
                 data-treemap-share="${share.toFixed(6)}" data-treemap-label="${escapeHtml(fullLabel)}" data-treemap-code="${escapeHtml(specialityCode)}"
                 style="left:${rectangle.x.toFixed(6)}%;top:${rectangle.y.toFixed(6)}%;width:${rectangle.width.toFixed(6)}%;height:${rectangle.height.toFixed(6)}%;--cell-hue:${205 + rectangle.index * 9}"
                 title="${escapeHtml(fullLabel)}: ${format(rectangle.applications)} applications (${share.toFixed(1)}%)">
                <span class="treemap-cell-label">${escapeHtml(printedLabel)}</span>
                <strong class="treemap-cell-metric"><span class="treemap-cell-count">${format(rectangle.applications)}</span><span class="treemap-cell-separator">&nbsp;&middot;&nbsp;</span><span class="treemap-cell-share">${share.toFixed(1)}%</span></strong>
            </div>`;
        }).join('');
        return `<div class="treemap treemap-${mode}">${cells}</div>`;
    }

    return `${render(compactItems, 'compact')}${render(fullItems, 'full')}
        <p class="treemap-summary treemap-summary-compact">Top ${format(compactItems.length)} of ${format(items.length)} specialities. Open Full view for more.</p>
        <p class="treemap-summary treemap-summary-full">Top ${format(Math.min(fullVisibleCount, items.length))} specialities${items.length > fullVisibleCount ? ' plus Other' : ''}; ${format(total)} applications total.</p>`;
}
function fitTreemapLabels(root) {
    if (!root) return;
    for (const cell of root.querySelectorAll('.treemap-cell')) {
        if (!cell.offsetWidth || !cell.offsetHeight) continue;
        const label = cell.querySelector('.treemap-cell-label');
        if (!label) continue;
        if (cell.classList.contains('is-tiny')) {
            label.textContent = cell.dataset.treemapCode || '';
            continue;
        }
        label.textContent = cell.dataset.treemapLabel || '';
        const overflows = label.scrollWidth > label.clientWidth + 1
            || label.scrollHeight > label.clientHeight + 1;
        if (!overflows) continue;
        cell.classList.remove('is-detailed', 'is-small');
        cell.classList.add('is-tiny');
        label.textContent = cell.dataset.treemapCode || '';
    }
}
function networkChart(edges) {
    if (!edges.length) return '<p class="muted">No university/program links for the selected filters.</p>';
    const sources = [...new Set(edges.map(edge => edge.source))].slice(0, 14);
    const targets = [...new Set(edges.map(edge => edge.target))].slice(0, 18);
    const width = 1600;
    const rowHeight = analyticsUi.fullLabels ? 56 : 38;
    const height = Math.max(420, Math.max(sources.length, targets.length) * rowHeight + 70);
    const sourceX = 570;
    const targetX = 1030;
    const sourcePoints = new Map(sources.map((name, index) => [name, {
        x: sourceX,
        y: 35 + index * (height - 70) / Math.max(1, sources.length - 1)
    }]));
    const targetPoints = new Map(targets.map((name, index) => [name, {
        x: targetX,
        y: 35 + index * (height - 70) / Math.max(1, targets.length - 1)
    }]));
    const visible = edges.filter(edge =>
        sourcePoints.has(edge.source) && targetPoints.has(edge.target)
    );
    const maximum = Math.max(...visible.map(edge => Number(edge.applications) || 0), 1);
    const links = visible.map(edge => {
        const source = sourcePoints.get(edge.source);
        const target = targetPoints.get(edge.target);
        return `<path class="network-link" stroke-width="${1 + 9 * Number(edge.applications) / maximum}" d="M ${source.x} ${source.y} C 740 ${source.y}, 860 ${target.y}, ${target.x} ${target.y}"><title>${escapeHtml(edge.source)} to ${escapeHtml(edge.target)}: ${format(edge.applications)} applications</title></path>`;
    }).join('');
    const labelLines = (name, maximum, limit = 3) => {
        const text = String(name || '').trim();
        if (!analyticsUi.fullLabels) return [shortLabel(text, maximum)];
        const lines = [];
        let line = '';
        for (const word of text.split(/ +/)) {
            if (!line || `${line} ${word}`.length <= maximum) {
                line = line ? `${line} ${word}` : word;
            } else {
                lines.push(line);
                line = word;
            }
        }
        if (line) lines.push(line);
        if (lines.length <= limit) return lines;
        return [...lines.slice(0, limit - 1), shortLabel(lines.slice(limit - 1).join(' '), maximum)];
    };
    const textNode = (name, point, side) => {
        const lines = labelLines(name, side === 'source' ? 54 : 58);
        const x = point.x + (side === 'source' ? -14 : 14);
        const y = point.y + 4 - (lines.length - 1) * 7;
        return `<g><title>${escapeHtml(name)}</title><text x="${x}" y="${y}" text-anchor="${side === 'source' ? 'end' : 'start'}">${lines.map((line, index) => `<tspan x="${x}" dy="${index ? 15 : 0}">${escapeHtml(line)}</tspan>`).join('')}</text></g>`;
    };
    const sourceNodes = [...sourcePoints.entries()].map(([name, point]) => textNode(name, point, 'source')).join('');
    const targetNodes = [...targetPoints.entries()].map(([name, point]) => textNode(name, point, 'target')).join('');
    return `<svg class="analytics-svg network-svg" viewBox="0 0 ${width} ${height}" role="img" aria-label="University and program network">${links}${sourceNodes}${targetNodes}</svg>`;
}
function allUniversityNetworkChart(competition) {
    const selected = [...analyticsUi.selectedUniversities]
        .filter(Boolean)
        .sort((left, right) => left.localeCompare(right));
    if (!selected.length) {
        return '<p class="muted">Select at least one university.</p>';
    }
    const selectedSet = new Set(selected);
    const edges = (Array.isArray(competition?.edges)
        ? competition.edges
        : []).filter(edge => selectedSet.has(edge.source)
            && selectedSet.has(edge.target));
    const options = selected.map(name =>
        `<option value="${escapeHtml(name)}"></option>`
    ).join('');
    return `<div class="all-network-root" data-all-network-root>
        <div class="all-network-toolbar">
            <label>Find university
                <span class="all-network-search">
                    <input type="search" list="all-network-university-options"
                        data-all-network-search
                        placeholder="Start typing a university name..."
                        autocomplete="off">
                    <button type="button" data-all-network-find>Show</button>
                </span>
            </label>
            <label>Visible links
                <select data-all-network-edge-limit>
                    <option value="500" ${analyticsUi.networkEdgeLimit === '500' ? 'selected' : ''}>Strongest 500</option>
                    <option value="1000" ${analyticsUi.networkEdgeLimit === '1000' ? 'selected' : ''}>Strongest 1,000</option>
                    <option value="2000" ${analyticsUi.networkEdgeLimit === '2000' ? 'selected' : ''}>Strongest 2,000</option>
                    <option value="5000" ${analyticsUi.networkEdgeLimit === '5000' ? 'selected' : ''}>Strongest 5,000</option>
                    <option value="all" ${analyticsUi.networkEdgeLimit === 'all' ? 'selected' : ''}>All ${format(edges.length)}</option>
                </select>
            </label>
            <label>Visible labels
                <span class="all-network-resolution">
                    <input type="range" min="0" max="150" step="5"
                        value="${analyticsUi.networkLabelLimit}" data-all-network-label-limit>
                    <output data-all-network-label-limit-value>${analyticsUi.networkLabelLimit}</output>
                </span>
            </label>
            <label>Node size
                <select data-all-network-size>
                    <option value="people" ${analyticsUi.networkSizeMetric === 'people' ? 'selected' : ''}>Unique applicants</option>
                    <option value="applications" ${analyticsUi.networkSizeMetric === 'applications' ? 'selected' : ''}>Applications</option>
                    <option value="firstPriorities" ${analyticsUi.networkSizeMetric === 'firstPriorities' ? 'selected' : ''}>First priorities</option>
                    <option value="programs" ${analyticsUi.networkSizeMetric === 'programs' ? 'selected' : ''}>Programs</option>
                    <option value="strength" ${analyticsUi.networkSizeMetric === 'strength' ? 'selected' : ''}>Connection strength</option>
                </select>
            </label>
            <label>Layout
                <select data-all-network-layout>
                    <option value="force" ${analyticsUi.networkLayout === 'force' ? 'selected' : ''}>Force</option>
                    <option value="radial" ${analyticsUi.networkLayout === 'radial' ? 'selected' : ''}>Radial</option>
                    <option value="clusters" ${analyticsUi.networkLayout === 'clusters' ? 'selected' : ''}>Leiden clusters</option>
                </select>
            </label>
            <label>Clustering
                <select data-all-network-clustering disabled>
                    <option value="leiden" selected>Leiden</option>
                </select>
            </label>
            <label data-all-network-leiden-control>Resolution
                <span class="all-network-resolution">
                    <input type="range" min="0.5" max="2" step="0.1"
                        value="${analyticsUi.networkResolution}" data-all-network-resolution>
                    <output data-all-network-resolution-value>${analyticsUi.networkResolution.toFixed(1)}</output>
                </span>
            </label>
            <label data-all-network-leiden-control title="Base seed for deterministic Leiden refinement and node order.">Seed
                <input class="all-network-number-input" type="number"
                    min="0" max="4294967295" step="1"
                    value="${analyticsUi.networkSeed}" data-all-network-seed>
            </label>
            <label data-all-network-leiden-control title="Leiden refinement randomness theta. The same seed and theta reproduce the same result.">Randomness theta
                <input class="all-network-number-input" type="number"
                    min="0" max="1" step="0.01"
                    value="${analyticsUi.networkRandomness}" data-all-network-randomness>
            </label>
            <label>Color palette
                <select data-all-network-palette>
                    <option value="ocean" ${analyticsUi.networkPalette === 'ocean' ? 'selected' : ''}>Ocean</option>
                    <option value="aurora" ${analyticsUi.networkPalette === 'aurora' ? 'selected' : ''}>Aurora</option>
                    <option value="sunset" ${analyticsUi.networkPalette === 'sunset' ? 'selected' : ''}>Sunset</option>
                    <option value="neon" ${analyticsUi.networkPalette === 'neon' ? 'selected' : ''}>Neon</option>
                    <option value="mono" ${analyticsUi.networkPalette === 'mono' ? 'selected' : ''}>Monochrome</option>
                    <option value="forest" ${analyticsUi.networkPalette === 'forest' ? 'selected' : ''}>Forest</option>
                    <option value="berry" ${analyticsUi.networkPalette === 'berry' ? 'selected' : ''}>Berry</option>
                    <option value="custom" ${analyticsUi.networkPalette === 'custom' ? 'selected' : ''}>Custom color</option>
                </select>
            </label>
            <label>Custom color
                <input class="all-network-color-input" type="color"
                    value="${analyticsUi.networkCustomColor}" data-all-network-custom-color>
            </label>
            <button type="button" data-all-network-reset>Reset view</button>
            <datalist id="all-network-university-options">${options}</datalist>
        </div>
        <div class="all-network-summary">
            <span>${format(selected.length)} universities</span>
            <span>${format(edges.length)} available links</span>
            <span data-all-network-cluster-summary>Detecting overlap clusters...</span>
            <span>Wheel = zoom; drag = move; click a node or connection</span>
        </div>
        <div class="all-network-stage">
            <div class="all-network-viewport">
                <canvas class="all-network-canvas" data-all-network-canvas
                    aria-label="Complete network of selected universities"></canvas>
                <div class="all-network-tooltip" data-all-network-tooltip hidden></div>
                <div class="all-network-legend${analyticsUi.networkLegendCollapsed ? ' is-collapsed' : ''}" data-all-network-legend>
                    <button type="button" class="all-network-legend-toggle"
                        data-all-network-legend-toggle
                        aria-expanded="${!analyticsUi.networkLegendCollapsed}"
                        title="Show or hide the Leiden community legend"><span>Legend</span><i aria-hidden="true"></i></button>
                    <div class="all-network-legend-content" data-all-network-legend-content></div>
                </div>
            </div>
            <aside class="all-network-details" data-all-network-details>
                <span class="competition-panel-eyebrow">Complete network</span>
                <h4>${format(selected.length)} universities</h4>
                <p class="muted">Click a node to isolate competitors or click a connection to inspect audience shares, priorities, specialities, and daily overlap.</p>
            </aside>
        </div>
    </div>`;
}

function universityCompetitionIndex(competition) {
    if (!competition || typeof competition !== 'object') {
        return {edges: [], nodeStrength: new Map(), edgesByUniversity: new Map()};
    }
    const cached = universityCompetitionIndexes.get(competition);
    if (cached) return cached;
    const edges = Array.isArray(competition.edges) ? competition.edges : [];
    const nodeStrength = new Map();
    const edgesByUniversity = new Map();
    for (const edge of edges) {
        const people = Number(edge.people) || 0;
        nodeStrength.set(edge.source,
            (nodeStrength.get(edge.source) || 0) + people);
        nodeStrength.set(edge.target,
            (nodeStrength.get(edge.target) || 0) + people);
        for (const university of [edge.source, edge.target]) {
            const universityEdges = edgesByUniversity.get(university) || [];
            universityEdges.push(edge);
            edgesByUniversity.set(university, universityEdges);
        }
    }
    const index = {edges, nodeStrength, edgesByUniversity};
    universityCompetitionIndexes.set(competition, index);
    return index;
}

function universityCompetitionChart(competition) {
    const index = universityCompetitionIndex(competition);
    const edges = index.edges;
    const availableUniversities = Array.isArray(
        competition?.availableUniversities
    ) ? competition.availableUniversities : [];
    if (!availableUniversities.length) {
        return '<p class="muted">No university overlap is available in this date range.</p>';
    }

    const requestedFocus = String(
        analyticsUi.competitionFocus || ''
    );
    const focus = availableUniversities.includes(requestedFocus)
        ? requestedFocus
        : '';
    if (requestedFocus && !focus) {
        analyticsUi.competitionFocus = '';
    }
    const focusOptions = availableUniversities.map(university =>
        `<option value="${escapeHtml(university)}"></option>`
    ).join('');
    const focusControls = `<div class="competition-focus-toolbar">
        <label>
            <span>Обрати конкретний університет</span>
            <span class="competition-focus-search">
                <input type="search" list="competition-university-options"
                    data-competition-focus-input
                    value="${escapeHtml(focus)}"
                    placeholder="Почніть вводити назву університету…"
                    autocomplete="off">
                <button type="button" data-competition-focus-apply>Показати зв’язки</button>
            </span>
        </label>
        ${focus ? '<button type="button" class="competition-focus-clear" data-competition-focus-clear>Скинути фокус</button>' : ''}
        <datalist id="competition-university-options">${focusOptions}</datalist>
    </div>`;

    if (!edges.length) {
        return `${focusControls}<div class="competition-empty-focus">
            Поточний набір університетів не утворює пар. Оберіть конкретний університет вище, щоб побачити всі його зв’язки за вибрані дати.
        </div>`;
    }

    const nodeStrength = index.nodeStrength;
    const focusEdges = focus
        ? index.edgesByUniversity.get(focus) || []
        : [];
    const competitorName = edge => edge.source === focus
        ? edge.target
        : edge.source;
    const competitors = focusEdges.map(edge => ({
        name: competitorName(edge),
        people: Number(edge.people) || 0,
        directions: edge.directions || []
    }));

    let nodes;
    let visibleEdges;
    if (focus) {
        visibleEdges = focusEdges.slice(0, 12);
        const focusedStrength = focusEdges.reduce(
            (total, edge) => total + (Number(edge.people) || 0),
            0
        );
        nodes = [[focus, focusedStrength], ...visibleEdges.map(edge => [
            competitorName(edge),
            Number(edge.people) || 0
        ])];
    } else {
        nodes = [...nodeStrength.entries()]
            .sort((left, right) => right[1] - left[1]
                || left[0].localeCompare(right[0]))
            .slice(0, 14);
        const nodeNames = new Set(nodes.map(([name]) => name));
        visibleEdges = edges
            .filter(edge => nodeNames.has(edge.source)
                && nodeNames.has(edge.target))
            .slice(0, 36);
    }

    const width = 1180;
    const height = 650;
    const centerX = width / 2;
    const centerY = 305;
    const radiusX = focus ? 410 : 345;
    const radiusY = 235;
    const positions = new Map(nodes.map(([name], index) => {
        if (focus && name === focus) {
            return [name, {
                x: centerX,
                y: centerY,
                angle: Math.PI / 2
            }];
        }
        if (!focus && nodes.length === 2) {
            const angle = index === 0 ? Math.PI : 0;
            return [name, {
                x: centerX + Math.cos(angle) * radiusX,
                y: centerY,
                angle
            }];
        }
        const positionIndex = focus ? index - 1 : index;
        const positionCount = focus ? nodes.length - 1 : nodes.length;
        const angle = -Math.PI / 2
            + positionIndex * Math.PI * 2
                / Math.max(1, positionCount);
        return [name, {
            x: centerX + Math.cos(angle) * radiusX,
            y: centerY + Math.sin(angle) * radiusY,
            angle
        }];
    }));
    const maximumEdge = Math.max(
        1,
        ...visibleEdges.map(edge => Number(edge.people) || 0)
    );
    const maximumNode = Math.max(
        1,
        ...nodes.map(([, value]) => value)
    );
    const links = visibleEdges.map(edge => {
        const source = positions.get(edge.source);
        const target = positions.get(edge.target);
        const people = Number(edge.people) || 0;
        const directions = (edge.directions || []).slice(0, 3)
            .map(direction => `${direction.speciality}: ${format(direction.people)}`)
            .join('; ');
        const detail = directions
            ? `; strongest shared directions: ${directions}`
            : '; no identical speciality in both universities';
        return `<line class="competition-edge ${focus ? 'is-focused' : ''}"
            x1="${source.x}" y1="${source.y}"
            x2="${target.x}" y2="${target.y}"
            stroke-width="${1.2 + 10 * Math.sqrt(people / maximumEdge)}">
            <title>${escapeHtml(edge.source)} ↔ ${escapeHtml(edge.target)}: ${format(people)} common applicants${escapeHtml(detail)}</title>
        </line>`;
    }).join('');
    const nodeElements = nodes.map(([name, strength]) => {
        const point = positions.get(name);
        const selected = focus && name === focus;
        const onRight = Math.cos(point.angle) >= 0;
        const labelX = selected
            ? point.x
            : point.x + (onRight ? 16 : -16);
        const labelLines = (() => {
            const text = String(name || '').trim();
            if (!analyticsUi.fullLabels) {
                return [shortLabel(text, selected ? 38 : 30)];
            }
            const maximum = selected ? 44 : 34;
            const lines = [];
            let line = '';
            for (const word of text.split(/\s+/)) {
                if (!line || `${line} ${word}`.length <= maximum) {
                    line = line ? `${line} ${word}` : word;
                } else {
                    lines.push(line);
                    line = word;
                }
            }
            if (line) lines.push(line);
            return lines.length ? lines : [''];
        })();
        const labelY = selected
            ? point.y + 34
            : point.y + 4 - (labelLines.length - 1) * 7;
        const anchor = selected ? 'middle' : onRight ? 'start' : 'end';
        const radius = selected
            ? 19
            : 7 + 9 * Math.sqrt(strength / maximumNode);
        const nodeTitle = selected
            ? `${name}: selected university, ${format(focusEdges.length)} competitors`
            : focus
                ? `${name}: ${format(strength)} common applicants with ${focus}`
                : `${name}: ${format(strength)} pair-overlap events across displayed links`;
        return `<g class="competition-node-group ${selected ? 'is-selected' : focus ? 'is-related' : ''}"
                role="button" tabindex="0"
                data-competition-university="${escapeHtml(name)}">
            <circle class="competition-node" cx="${point.x}" cy="${point.y}" r="${radius}">
                <title>${escapeHtml(nodeTitle)}</title>
            </circle>
            <text class="competition-node-label" x="${labelX}" y="${labelY}" text-anchor="${anchor}">
                ${labelLines.map((line, lineIndex) => `<tspan x="${labelX}" dy="${lineIndex ? 15 : 0}">${escapeHtml(line)}</tspan>`).join('')}
            </text>
        </g>`;
    }).join('');

    const topPairs = (focus ? focusEdges : edges).slice(0, 12);
    const pairRows = topPairs.map(edge => {
        const directions = edge.directions || [];
        const maximumDirection = Math.max(
            1,
            ...directions.map(direction => Number(direction.people) || 0)
        );
        const directionHtml = directions.length
            ? `<div class="competition-directions">${directions.slice(0, 5).map(direction => {
                const people = Number(direction.people) || 0;
                return `<div class="competition-direction" title="${escapeHtml(direction.speciality)}: ${format(people)} common applicants">
                    <span>${escapeHtml(shortLabel(direction.speciality, 54))}</span>
                    <span class="competition-direction-track"><span class="competition-direction-fill" style="width:${people / maximumDirection * 100}%"></span></span>
                    <strong>${format(people)}</strong>
                </div>`;
            }).join('')}</div>`
            : '<span class="muted">The applicants overlap, but not within an identical speciality.</span>';
        return `<tr>
            <td><div class="competition-pair-name" title="${escapeHtml(edge.source)} versus ${escapeHtml(edge.target)}">
                <div class="competition-pair-university is-source"><span>A</span><strong>${escapeHtml(shortLabel(edge.source, 58))}</strong></div>
                <div class="competition-pair-connector">competes with</div>
                <div class="competition-pair-university is-target"><span>B</span><strong>${escapeHtml(shortLabel(edge.target, 58))}</strong></div>
            </div></td>
            <td>${format(edge.people)}</td>
            <td>${directionHtml}</td>
        </tr>`;
    }).join('');

    const totalFocusedOverlap = competitors.reduce(
        (total, competitor) => total + competitor.people,
        0
    );
    const focusPanel = focus ? `<aside class="competition-focus-panel">
        <span class="competition-panel-eyebrow">Обраний університет</span>
        <h4 title="${escapeHtml(focus)}">${escapeHtml(focus)}</h4>
        <div class="competition-panel-total">
            <strong>${format(totalFocusedOverlap)}</strong>
            <span>перетинів у парах з іншими університетами</span>
        </div>
        <h5>Основні конкуренти</h5>
        <ol class="competition-competitors">
            ${competitors.slice(0, 10).map((competitor, index) => {
                const direction = competitor.directions[0];
                return `<li>
                    <button type="button" data-competition-university="${escapeHtml(competitor.name)}" title="Перемкнути фокус на ${escapeHtml(competitor.name)}">
                        <span class="competition-competitor-rank">${index + 1}</span>
                        <span class="competition-competitor-name">
                            <span>${escapeHtml(shortLabel(competitor.name, 46))}</span>
                            <strong>${format(competitor.people)} спільних абітурієнтів</strong>
                            ${direction ? `<small>${escapeHtml(shortLabel(direction.speciality, 42))} · ${format(direction.people)}</small>` : ''}
                        </span>
                    </button>
                </li>`;
            }).join('')}
        </ol>
    </aside>` : '';

    const summary = focus
        ? `<div class="competition-summary">
            <span>${format(focusEdges.length)} зв’язків обраного університету</span>
            <span>На графіку: ${format(visibleEdges.length)} найсильніших</span>
            <span>Товщина лінії = спільні абітурієнти</span>
        </div>`
        : `<div class="competition-summary">
            <span>${format(edges.length)} university pairs in the active filters</span>
            <span>Graph: ${format(nodes.length)} strongest universities / ${format(visibleEdges.length)} links</span>
            <span>Click a university to focus its links</span>
        </div>`;

    return `${focusControls}
    <div class="competition-explorer ${focus ? 'has-focus' : ''}">
        <div class="competition-graph-pane">
            ${summary}
            <div class="competition-canvas">
                <div class="competition-zoom-controls" aria-label="Graph zoom controls">
                    <button type="button" data-competition-zoom-out title="Zoom out">&minus;</button>
                    <span class="competition-zoom-value" data-competition-zoom-value>100%</span>
                    <button type="button" data-competition-zoom-in title="Zoom in">+</button>
                    <button type="button" data-competition-zoom-reset title="Reset graph zoom">Reset</button>
                    <span class="competition-zoom-hint">Wheel to zoom</span>
                </div>
                <svg class="competition-network ${focus ? 'is-focused' : ''}"
                    viewBox="-260 -80 1700 810"
                    data-base-view-box="-260 -80 1700 810"
                    data-zoom="1"
                    role="img"
                    aria-label="Network of universities connected by common applicants">${links}${nodeElements}</svg>
            </div>
        </div>
        ${focusPanel}
    </div>
    <div class="table-wrap"><table class="competition-table">
        <thead><tr><th>University pair</th><th>Common applicants</th><th>Strongest shared specialities</th></tr></thead>
        <tbody>${pairRows}</tbody>
    </table></div>`;
}

function trendClass(value) {
    return Number(value) > 0 ? 'trend-positive' : Number(value) < 0 ? 'trend-negative' : '';
}

function rankDeltaCell(row) {
    if (row.rankStatus === 'new') {
        return '<td class="trend-positive">new</td>';
    }
    if (row.rankStatus !== 'ranked') {
        return '<td>&mdash;</td>';
    }
    const prefix = Number(row.rankChange) > 0 ? '+' : '';
    return `<td class="${trendClass(row.rankChange)}">${prefix}${format(row.rankChange)}</td>`;
}

function trendTable(title, trend) {
    if (!trend || !trend.available) {
        return analyticsCard(title, 'Range comparison', '<p class="muted">Select at least two observed dates.</p>', true);
    }
    const rows = trend.entities || [];
    const rapid = trend.rapidGrowth || [];
    const stalled = trend.stalled || [];
    const sign = value => Number(value) > 0 ? '+' : '';
    const tableClass = 'table-wrap analytics-scroll-table';
    return analyticsCard(title, `Selected range: ${trend.firstDate} — ${trend.latestDate}. Daily apps change = applications on the last selected date minus applications on the preceding selected date.`, `
        <div class="${tableClass}"><table class="trend-table"><thead><tr><th>Entity</th><th>People first observed</th><th>Apps in range</th><th>First priorities</th><th>End rank</th><th>Rank Δ</th><th title="Formula: applications on the last selected date minus applications on the preceding selected date.">Change in daily applications</th></tr></thead><tbody>
            ${rows.map(row => `<tr><td title="${escapeHtml(row.label)}" data-analytics-full-label="${escapeHtml(row.label)}" data-analytics-full-label-limit="48">${escapeHtml(shortLabel(row.label, 48))}</td><td>${format(row.peopleGrowth)}</td><td>${format(row.applicationGrowth)}</td><td>${format(row.firstPriorityGrowth)}</td><td>${row.rank == null ? '&mdash;' : format(row.rank)}</td>${rankDeltaCell(row)}<td class="${trendClass(row.acceleration)}" title="Formula: ${format(row.latestApplications)} - ${format(row.previousApplications)} = ${sign(row.acceleration)}${format(row.acceleration)}">${sign(row.acceleration)}${format(row.acceleration)}</td></tr>`).join('')}
        </tbody></table></div>
        <div class="chart-grid"><div><strong>Rapid growth on the last date</strong><ul class="analytics-list">${rapid.length ? rapid.map(row => `<li title="${escapeHtml(row.label)}" data-analytics-full-label="${escapeHtml(row.label)}" data-analytics-full-label-limit="54"><span data-analytics-full-label-text>${escapeHtml(shortLabel(row.label, 54))}</span>: +${format(row.latestApplications)} apps</li>`).join('') : '<li>None under the configured threshold.</li>'}</ul></div><div><strong>Demand stopped on the last date</strong><ul class="analytics-list">${stalled.length ? stalled.map(row => `<li title="${escapeHtml(row.label)}" data-analytics-full-label="${escapeHtml(row.label)}" data-analytics-full-label-limit="54">${escapeHtml(shortLabel(row.label, 54))}</li>`).join('') : '<li>No stop after the preceding date.</li>'}</ul></div></div>`, true);
}
function shortLabel(value, length) {
    const text = String(value || '');
    return analyticsUi.fullLabels || text.length <= length
        ? text
        : `${text.slice(0, Math.max(1, length - 1))}…`;
}

function analyticsSection(id, title, subtitle, content) {
    const collapsed = analyticsUi.collapsed.has(id);
    const sectionNumbers = {
        overview: '01',
        rankings: '02',
        relationships: '03',
        comparison: '04',
        growth: '05'
    };
    return `<section class="analytics-section ${collapsed ? 'collapsed' : ''}" data-section="${id}">
        <button type="button" class="analytics-section-head" data-section-toggle aria-expanded="${!collapsed}">
            <span class="analytics-section-title">
                <span class="analytics-section-index">${sectionNumbers[id] || '—'}</span>
                <span><h2>${escapeHtml(title)}</h2><p>${escapeHtml(subtitle)}</p></span>
            </span>
            <span class="analytics-section-toggle" aria-hidden="true"></span>
        </button>
        <div class="analytics-section-body">${content}</div>
    </section>`;
}
function analyticsNumber(value, digits = 0) {
    const number = Number(value) || 0;
    return new Intl.NumberFormat(undefined, {
        minimumFractionDigits: digits,
        maximumFractionDigits: digits
    }).format(number);
}

function overviewCards(overview) {
    const universities = Number(overview.universities) || 0;
    const activeUniversities = Number(overview.activeUniversities) || 0;
    const catalogOffers = Number(overview.catalogOffers) || 0;
    const processedOffers = Number(report.summary?.completedOffers) || 0;
    const applications = Number(overview.applications) || 0;
    const firstPriorities = Number(overview.firstPriorities) || 0;
    const averageScore = overview.averageScore === null || overview.averageScore === undefined
        ? null : Number(overview.averageScore);
    const budget = Number(overview.budget) || 0;
    const contract = Number(overview.contract) || 0;
    const share = budget + contract ? budget / (budget + contract) * 100 : 0;
    const card = (label, value, note) => `<article class="analytics-kpi"><span>${label}</span><strong>${value}</strong><small>${note}</small></article>`;
    return `<div class="analytics-grid analytics-overview">
        ${card('Universities', analyticsNumber(universities), `${analyticsNumber(activeUniversities)} have applications in the selected dates.`)}
        ${card('Offers with applications', analyticsNumber(catalogOffers), processedOffers
            ? `Of ${analyticsNumber(processedOffers)} processed offers, this counts only those with at least one application under the active filters.`
            : 'Distinct offers with at least one application under the active filters.')}
        ${card('Applications', analyticsNumber(applications), 'Applications first observed in the selected date range.')}
        ${card('First priorities', analyticsNumber(firstPriorities), 'Applications whose stated priority is 1.')}
        ${card('Avg competition score', averageScore === null ? '&mdash;' : analyticsNumber(averageScore, 1), 'Mean stored competition_score across scored applications; multiple applications count separately.')}
        ${card('Budget / contract', `${analyticsNumber(budget)} / ${analyticsNumber(contract)}`, `${analyticsNumber(share, 1)}% of filtered requests marked for budget.`)}
    </div>`;
}
function applyAnalyticsSettings(workspace) {
    if (!workspace) return;
    workspace.dataset.density = analyticsUi.density;
    workspace.style.setProperty('--analytics-zoom', String(analyticsUi.zoom / 100));
    workspace.style.zoom = String(analyticsUi.zoom / 100);
}

function exportValue(value) {
    if (value instanceof Map) {
        return Object.fromEntries([...value.entries()].map(([key, item]) => [
            String(key), exportValue(item)
        ]));
    }
    if (value instanceof Set) return [...value].map(exportValue);
    if (Array.isArray(value)) return value.map(exportValue);
    if (value && typeof value === 'object') {
        return Object.fromEntries(Object.entries(value).map(([key, item]) => [
            key, exportValue(item)
        ]));
    }
    return value;
}

function exportFilters() {
    return {
        startDate: analyticsUi.startDate || null,
        endDate: analyticsUi.endDate || null,
        universities: [...analyticsUi.selectedUniversities].sort((left, right) =>
            left.localeCompare(right)),
        competitionScore: {
            minimum: analyticsUi.minimumCompetitionScore === ''
                ? null : Number(analyticsUi.minimumCompetitionScore),
            maximum: analyticsUi.maximumCompetitionScore === ''
                ? null : Number(analyticsUi.maximumCompetitionScore)
        },
        priorities: [...analyticsUi.selectedPriorities]
            .sort((left, right) => left - right)
    };
}

function heatmapExportRows(heatmap) {
    const cells = new Map((heatmap?.cells || []).map(cell => [
        `${cell.row}\u001f${cell.column}`, Number(cell.applications) || 0
    ]));
    return (heatmap?.rows || []).flatMap(university =>
        (heatmap?.columns || []).map(speciality => ({
            university,
            speciality,
            applications: cells.get(`${university}\u001f${speciality}`) || 0
        }))
    );
}

function cardExportDescriptor(card) {
    const view = activeAnalyticsView || buildFilteredAnalytics();
    const title = card.dataset.cardTitle || 'Analytics card';
    const trends = view.trends || {};
    const descriptors = {
        'University ranking': {data: view.universities || [], csvRows: view.universities || []},
        'Speciality ranking': {data: view.specialities || [], csvRows: view.specialities || []},
        'Score distribution': {data: view.scoreDistribution || [], csvRows: view.scoreDistribution || []},
        'Average NMT score distribution': {data: view.nmtAverageDistribution || [], csvRows: view.nmtAverageDistribution || []},
        'NMT 200-score subjects': {data: view.nmtPerfectScoreDistribution || [], csvRows: view.nmtPerfectScoreDistribution || []},
        'Priority distribution': {data: view.priorityDistribution || [], csvRows: view.priorityDistribution || []},
        'University × speciality heatmap': {
            data: view.heatmap || {}, csvRows: heatmapExportRows(view.heatmap)
        },
        'University ↔ university competition': {data: view.universityCompetition || {}},
        'Complete university network': {data: view.universityCompetition || {}},
        'University ↔ program network': {data: view.network || []},
        'Budget / contract': {data: view.universities || []},
        'Speciality treemap': {data: view.specialities || []},
        'University growth': {data: trends.universities || {}, csvRows: trends.universities?.entities || []},
        'Speciality growth': {data: trends.specialities || {}, csvRows: trends.specialities?.entities || []},
        'Program growth': {data: trends.programs || {}, csvRows: trends.programs?.entities || []}
    };
    return descriptors[title] || {data: {visibleText: card.innerText.trim()}};
}

function exportFileStem(title) {
    const safe = String(title || 'analytics')
        .toLowerCase()
        .replace(/[^a-z0-9]+/gi, '-')
        .replace(/(^-|-$)/g, '');
    return safe || 'analytics';
}

function downloadBlob(blob, filename) {
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function csvCell(value) {
    const text = value == null ? ''
        : typeof value === 'object' ? JSON.stringify(exportValue(value))
            : String(value);
    return `"${text.replaceAll('"', '""')}"`;
}

function exportCsv(title, rows) {
    const values = Array.isArray(rows) ? rows : [];
    const columns = [...new Set(values.flatMap(row => Object.keys(row || {})))];
    const content = [columns.join(','), ...values.map(row =>
        columns.map(column => csvCell(row?.[column])).join(','))]
        .join('\r\n');
    downloadBlob(new Blob([content], {type: 'text/csv;charset=utf-8'}),
        `${exportFileStem(title)}.csv`);
}

function inlineSvgStyles(source, copy) {
    const properties = [
        'fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-linejoin',
        'opacity', 'font-family', 'font-size', 'font-weight', 'text-anchor',
        'paint-order', 'dominant-baseline'
    ];
    const sourceElements = [source, ...source.querySelectorAll('*')];
    const copyElements = [copy, ...copy.querySelectorAll('*')];
    sourceElements.forEach((element, index) => {
        const style = window.getComputedStyle(element);
        const inline = properties.map(property => `${property}:${style.getPropertyValue(property)}`)
            .filter(value => !value.endsWith(':')).join(';');
        if (inline) copyElements[index]?.setAttribute('style', inline);
    });
}

function serializedSvg(svg) {
    const copy = svg.cloneNode(true);
    copy.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
    const box = svg.viewBox?.baseVal;
    if (!copy.getAttribute('width')) copy.setAttribute('width', String(box?.width || svg.clientWidth || 1200));
    if (!copy.getAttribute('height')) copy.setAttribute('height', String(box?.height || svg.clientHeight || 700));
    inlineSvgStyles(svg, copy);
    return new XMLSerializer().serializeToString(copy);
}

function exportSvg(title, svg) {
    downloadBlob(new Blob([serializedSvg(svg)], {type: 'image/svg+xml;charset=utf-8'}),
        `${exportFileStem(title)}.svg`);
}

function exportCanvasPng(title, canvas) {
    canvas.toBlob(blob => {
        if (blob) downloadBlob(blob, `${exportFileStem(title)}.png`);
    }, 'image/png');
}

function exportSvgPng(title, svg) {
    const source = new Blob([serializedSvg(svg)], {type: 'image/svg+xml;charset=utf-8'});
    const url = URL.createObjectURL(source);
    const image = new Image();
    image.onload = () => {
        const box = svg.viewBox?.baseVal;
        const width = Math.max(1, Math.round(box?.width || svg.clientWidth || 1200));
        const height = Math.max(1, Math.round(box?.height || svg.clientHeight || 700));
        const canvas = document.createElement('canvas');
        canvas.width = width * 2;
        canvas.height = height * 2;
        const context = canvas.getContext('2d');
        context.fillStyle = '#081321';
        context.fillRect(0, 0, canvas.width, canvas.height);
        context.drawImage(image, 0, 0, canvas.width, canvas.height);
        URL.revokeObjectURL(url);
        exportCanvasPng(title, canvas);
    };
    image.onerror = () => URL.revokeObjectURL(url);
    image.src = url;
}

function toggleAnalyticsExportMenu(card) {
    const menu = card.querySelector('[data-card-export-menu]');
    const trigger = card.querySelector('[data-card-action="export"]');
    if (!menu || !trigger) return;
    const opening = menu.hidden;
    document.querySelectorAll('[data-card-export-menu]').forEach(item => {
        item.hidden = true;
        item.closest('.analytics-card')?.querySelector('[data-card-action="export"]')
            ?.setAttribute('aria-expanded', 'false');
    });
    if (!opening) return;
    const descriptor = cardExportDescriptor(card);
    const svg = card.querySelector('.analytics-card-body svg');
    const canvas = card.querySelector('.analytics-card-body canvas');
    menu.innerHTML = `
        <button type="button" data-card-export="json">JSON data</button>
        ${Array.isArray(descriptor.csvRows) ? '<button type="button" data-card-export="csv">CSV data</button>' : ''}
        ${svg ? '<button type="button" data-card-export="svg">SVG image</button>' : ''}
        ${(svg || canvas) ? '<button type="button" data-card-export="png">PNG image</button>' : ''}`;
    menu.hidden = false;
    trigger.setAttribute('aria-expanded', 'true');
}

function exportAnalyticsCard(card, format) {
    const title = card.dataset.cardTitle || 'analytics-card';
    const descriptor = cardExportDescriptor(card);
    if (format === 'json') {
        const payload = {
            schemaVersion: 1,
            exportedAt: new Date().toISOString(),
            card: {title, description: card.querySelector('.analytics-card-head p')?.textContent?.trim() || ''},
            filters: exportFilters(),
            data: exportValue(descriptor.data)
        };
        downloadBlob(new Blob([JSON.stringify(payload, null, 2)], {type: 'application/json;charset=utf-8'}),
            `${exportFileStem(title)}.json`);
    } else if (format === 'csv' && Array.isArray(descriptor.csvRows)) {
        exportCsv(title, descriptor.csvRows);
    } else if (format === 'svg') {
        const svg = card.querySelector('.analytics-card-body svg');
        if (svg) exportSvg(title, svg);
    } else if (format === 'png') {
        const canvas = card.querySelector('.analytics-card-body canvas');
        const svg = card.querySelector('.analytics-card-body svg');
        if (canvas) exportCanvasPng(title, canvas);
        else if (svg) exportSvgPng(title, svg);
    }
}
function rerenderCompetitionFocus(container, university) {
    analyticsUi.competitionFocus = String(university || '');
    const card = [...container.querySelectorAll('.analytics-card')]
        .find(candidate => candidate.querySelector(
            '[data-competition-focus-input]'
        ));
    const body = card?.querySelector('.analytics-card-body');
    if (!body || !activeAnalyticsView) {
        renderAnalytics();
        return;
    }
    body.innerHTML = universityCompetitionChart(
        activeAnalyticsView.universityCompetition || {}
    );
}

function refreshAnalyticsLabels(container) {
    container.querySelectorAll('[data-analytics-full-label]').forEach(label => {
        const value = label.dataset.analyticsFullLabel || '';
        const limit = Number(label.dataset.analyticsFullLabelLimit) || 52;
        const text = shortLabel(value, limit);
        const textNode = label.querySelector('[data-analytics-full-label-text]');
        if (textNode) textNode.textContent = text;
        else label.textContent = text;
    });
    const programNetworkCard = [...container.querySelectorAll('.analytics-card')]
        .find(card => card.dataset.cardTitle === 'University ↔ program network');
    const programNetworkBody = programNetworkCard?.querySelector('.analytics-card-body');
    if (programNetworkBody && activeAnalyticsView) {
        programNetworkBody.innerHTML = networkChart(activeAnalyticsView.network || []);
    }
    const competitionCard = [...container.querySelectorAll('.analytics-card')]
        .find(card => card.querySelector('[data-competition-focus-input]'));
    const competitionBody = competitionCard?.querySelector('.analytics-card-body');
    if (competitionBody && activeAnalyticsView) {
        competitionBody.innerHTML = universityCompetitionChart(
            activeAnalyticsView.universityCompetition || {}
        );
    }
    allUniversityNetworkRenderer?.refreshLabels();
}

function applyCompetitionFocusInput(container) {
    const input = container.querySelector(
        '[data-competition-focus-input]'
    );
    if (!input) return;
    const requested = input.value.trim();
    const available = [...container.querySelectorAll(
        '#competition-university-options option'
    )].map(option => option.value);
    const normalized = requested.toLocaleLowerCase();
    const resolved = available.find(name => name === requested)
        || available.find(name =>
            name.toLocaleLowerCase() === normalized
        )
        || available.find(name =>
            name.toLocaleLowerCase().startsWith(normalized)
        )
        || available.find(name =>
            name.toLocaleLowerCase().includes(normalized)
        );
    if (!requested || !resolved) {
        input.setCustomValidity(
            'Оберіть університет зі списку.'
        );
        input.reportValidity();
        return;
    }
    input.setCustomValidity('');
    rerenderCompetitionFocus(container, resolved);
}
function competitionSvgPoint(svg, clientX, clientY) {
    const point = svg.createSVGPoint();
    point.x = clientX;
    point.y = clientY;
    const matrix = svg.getScreenCTM();
    return matrix ? point.matrixTransform(matrix.inverse()) : null;
}

function setCompetitionZoom(svg, requestedZoom, clientX, clientY) {
    if (!svg) return;
    const base = String(svg.dataset.baseViewBox || '')
        .trim().split(/\s+/).map(Number);
    if (base.length !== 4 || base.some(value => !Number.isFinite(value))) return;
    const current = Number(svg.dataset.zoom) || 1;
    const zoom = Math.max(.45, Math.min(3, Number(requestedZoom) || 1));
    const viewBox = svg.viewBox.baseVal;
    const pointer = Number.isFinite(clientX) && Number.isFinite(clientY)
        ? competitionSvgPoint(svg, clientX, clientY)
        : null;
    const focusX = pointer ? pointer.x : viewBox.x + viewBox.width / 2;
    const focusY = pointer ? pointer.y : viewBox.y + viewBox.height / 2;
    const fractionX = viewBox.width ? (focusX - viewBox.x) / viewBox.width : .5;
    const fractionY = viewBox.height ? (focusY - viewBox.y) / viewBox.height : .5;
    const nextWidth = base[2] / zoom;
    const nextHeight = base[3] / zoom;
    svg.setAttribute('viewBox', [
        focusX - fractionX * nextWidth,
        focusY - fractionY * nextHeight,
        nextWidth,
        nextHeight
    ].join(' '));
    svg.dataset.zoom = String(zoom);
    const readout = svg.closest('.competition-canvas')
        ?.querySelector('[data-competition-zoom-value]');
    if (readout) readout.textContent = `${Math.round(zoom * 100)}%`;
}

function resetCompetitionZoom(svg) {
    if (!svg) return;
    svg.setAttribute('viewBox', svg.dataset.baseViewBox);
    svg.dataset.zoom = '1';
    const readout = svg.closest('.competition-canvas')
        ?.querySelector('[data-competition-zoom-value]');
    if (readout) readout.textContent = '100%';
}

function scheduleAllUniversityNetwork(container, competition) {
    if (allUniversityNetworkObserver) {
        allUniversityNetworkObserver.disconnect();
        allUniversityNetworkObserver = null;
    }
    if (allUniversityNetworkVisibilityObserver) {
        allUniversityNetworkVisibilityObserver.disconnect();
        allUniversityNetworkVisibilityObserver = null;
    }
    allUniversityNetworkRenderer = null;
    const root = container.querySelector('[data-all-network-root]');
    if (!root) return;
    const summary = root.querySelector('[data-all-network-cluster-summary]');
    const start = () => {
        if (root.dataset.networkInitialized === 'true') return;
        root.dataset.networkInitialized = 'true';
        if (allUniversityNetworkVisibilityObserver) {
            allUniversityNetworkVisibilityObserver.disconnect();
            allUniversityNetworkVisibilityObserver = null;
        }
        if (summary) summary.textContent = 'Preparing the network…';
        window.requestAnimationFrame(() => window.setTimeout(() => {
            initializeAllUniversityNetwork(container, competition);
        }, 0));
    };
    if (!('IntersectionObserver' in window)) {
        start();
        return;
    }
    allUniversityNetworkVisibilityObserver = new IntersectionObserver(entries => {
        if (entries.some(entry => entry.isIntersecting)) start();
    }, {root: container, rootMargin: '240px 0px'});
    allUniversityNetworkVisibilityObserver.observe(root);
}

function initializeAllUniversityNetwork(container, competition) {
    const root = container.querySelector('[data-all-network-root]');
    if (!root) return;
    if (allUniversityNetworkObserver) {
        allUniversityNetworkObserver.disconnect();
        allUniversityNetworkObserver = null;
    }
    if (allUniversityNetworkVisibilityObserver) {
        allUniversityNetworkVisibilityObserver.disconnect();
        allUniversityNetworkVisibilityObserver = null;
    }

    const canvas = root.querySelector('[data-all-network-canvas]');
    const viewport = canvas.closest('.all-network-viewport');
    const tooltip = root.querySelector('[data-all-network-tooltip]');
    const details = root.querySelector('[data-all-network-details]');
    const selectedNames = [...analyticsUi.selectedUniversities]
        .filter(Boolean)
        .sort((left, right) => left.localeCompare(right));
    const selectedSet = new Set(selectedNames);
    const metricRows = new Map((Array.isArray(competition?.nodes)
        ? competition.nodes
        : []).map(row => [String(row.name || ''), row]));
    const edges = (Array.isArray(competition?.edges)
        ? competition.edges
        : []).filter(edge => selectedSet.has(edge.source)
            && selectedSet.has(edge.target))
        .map(edge => ({
            source: edge.source,
            target: edge.target,
            people: Number(edge.people) || 0,
            sourceFirstPriorities: Number(edge.sourceFirstPriorities) || 0,
            targetFirstPriorities: Number(edge.targetFirstPriorities) || 0,
            directions: Array.isArray(edge.directions) ? edge.directions : [],
            daily: Array.isArray(edge.daily) ? edge.daily : []
        })).filter(edge => edge.people > 0)
        .sort((left, right) => right.people - left.people
            || left.source.localeCompare(right.source)
            || left.target.localeCompare(right.target));
    const strengths = new Map(selectedNames.map(name => [name, 0]));
    for (const edge of edges) {
        strengths.set(edge.source, (strengths.get(edge.source) || 0) + edge.people);
        strengths.set(edge.target, (strengths.get(edge.target) || 0) + edge.people);
    }
    const edgeLookup = new Map(selectedNames.map(name => [name, new Map()]));
    for (const edge of edges) {
        edge.key = `${edge.source}${edge.target}`;
        edgeLookup.get(edge.source)?.set(edge.target, edge);
        edgeLookup.get(edge.target)?.set(edge.source, edge);
    }
    const isolatedNames = new Set(selectedNames.filter(name =>
        (edgeLookup.get(name)?.size || 0) === 0
    ));
    const isIsolatedNode = node => isolatedNames.has(node?.name);
    const nodes = selectedNames.map(name => {
        const metrics = metricRows.get(name) || {};
        return {
            name,
            people: Number(metrics.people) || 0,
            applications: Number(metrics.applications) || 0,
            firstPriorities: Number(metrics.firstPriorities) || 0,
            programs: Number(metrics.programs) || 0,
            strength: strengths.get(name) || 0,
            x: 0,
            y: 0,
            rank: 0,
            cluster: -1,
            layouts: {}
        };
    }).sort((left, right) => right.strength - left.strength
        || left.name.localeCompare(right.name));
    const nodeByName = new Map(nodes.map(node => [node.name, node]));
    nodes.forEach((node, index) => { node.rank = index; });
    const connectedNodes = nodes.filter(node => !isIsolatedNode(node));
    const isolatedNodes = nodes.filter(isIsolatedNode);
    const leidenIndexByName = new Map(connectedNodes.map((node, index) => [
        node.name,
        index
    ]));
    const goldenAngle = Math.PI * (3 - Math.sqrt(5));
    const fitLayoutPositions = (positions, paddingX, paddingY) => {
        if (!positions.length) return;
        const minimumX = Math.min(...positions.map(position => position.x));
        const maximumX = Math.max(...positions.map(position => position.x));
        const minimumY = Math.min(...positions.map(position => position.y));
        const maximumY = Math.max(...positions.map(position => position.y));
        const spanX = Math.max(.0001, maximumX - minimumX);
        const spanY = Math.max(.0001, maximumY - minimumY);
        const scale = Math.min(
            (1 - paddingX * 2) / spanX,
            (1 - paddingY * 2) / spanY
        );
        const centerX = (minimumX + maximumX) / 2;
        const centerY = (minimumY + maximumY) / 2;
        positions.forEach(position => {
            position.x = .5 + (position.x - centerX) * scale;
            position.y = .5 + (position.y - centerY) * scale;
        });
    };
    const forceEdges = edges.slice(0, Math.min(2500, edges.length));
    const maximumLayoutEdge = Math.max(
        1,
        ...forceEdges.map(edge => edge.people)
    );
    const leidenEdges = edges.map(edge => ({
        source: leidenIndexByName.get(edge.source),
        target: leidenIndexByName.get(edge.target),
        weight: Number(edge.people) || 0
    })).filter(edge => Number.isInteger(edge.source)
        && Number.isInteger(edge.target)
        && edge.source !== edge.target
        && edge.weight > 0);

    let hubs = [];
    let clusterGroups = [];
    let leidenQuality = 0;
    let leidenLevels = 0;
    let leidenIterations = 0;
    let leidenSeed = analyticsUi.networkSeed;
    let leidenBaseSeed = analyticsUi.networkSeed;
    let leidenDiagnostics = {};
    let leidenStarts = 3;
    let clustersReady = false;
    function calculateClusterLayout(resolution) {
        if (!window.EdboLeiden) {
            throw new Error('The local Leiden module was not loaded.');
        }
        const result = connectedNodes.length
            ? window.EdboLeiden.runLeidenBestOf({
                count: connectedNodes.length,
                edges: leidenEdges
            }, {
                resolution,
                iterations: -1,
                seed: analyticsUi.networkSeed,
                randomness: analyticsUi.networkRandomness,
                starts: leidenStarts
            })
            : {
                partition: [],
                quality: 0,
                levels: 0,
                iterations: 0,
                seed: analyticsUi.networkSeed,
                baseSeed: analyticsUi.networkSeed,
                diagnostics: {
                    partitionValid: true,
                    communitiesConnected: true,
                    qualityNonDecreasing: true,
                    locallyOptimal: true,
                    weightPreserved: true
                }
            };

        leidenQuality = result.quality;
        leidenLevels = result.levels;
        leidenIterations = result.iterations;
        leidenSeed = result.seed;
        leidenBaseSeed = result.baseSeed;
        leidenDiagnostics = result.diagnostics;
        const groups = new Map();
        connectedNodes.forEach((node, index) => {
            const group = groups.get(result.partition[index]) || [];
            group.push(node);
            groups.set(result.partition[index], group);
        });
        const orderedGroups = [...groups.values()]
            .map(group => group.sort((left, right) =>
                right.strength - left.strength
                    || left.name.localeCompare(right.name)
            ))
            .sort((left, right) =>
                right.reduce((sum, node) => sum + node.strength, 0)
                    - left.reduce((sum, node) => sum + node.strength, 0)
                    || left[0].name.localeCompare(right[0].name)
            );
        clusterGroups = orderedGroups;
        hubs = orderedGroups.map(group => group[0]);
        orderedGroups.forEach((group, cluster) => {
            group.forEach(node => { node.cluster = cluster; });
        });
        isolatedNodes.forEach(node => { node.cluster = -1; });

        const clusterCenters = hubs.map((hub, index) => {
            const angle = -Math.PI / 2
                + index * Math.PI * 2 / Math.max(1, hubs.length);
            return {
                x: .5 + Math.cos(angle) * .31,
                y: .5 + Math.sin(angle) * .29,
                hub
            };
        });
        orderedGroups.forEach((group, cluster) => {
            const center = clusterCenters[cluster] || {x: .5, y: .5};
            const groupRadius = Math.min(
                .155,
                .045 + Math.sqrt(group.length / Math.max(1, connectedNodes.length)) * .23
            );
            group.forEach((node, index) => {
                if (index === 0) {
                    node.x = center.x;
                    node.y = center.y;
                } else {
                    const radius = Math.sqrt(
                        index / Math.max(1, group.length - 1)
                    ) * groupRadius;
                    const angle = index * goldenAngle;
                    node.x = center.x + Math.cos(angle) * radius;
                    node.y = center.y + Math.sin(angle) * radius;
                }
            });
        });
        for (let iteration = 0; iteration < 72; iteration++) {
            const forces = nodes.map(() => ({x: 0, y: 0}));
            for (let leftIndex = 0; leftIndex < nodes.length; leftIndex++) {
                for (let rightIndex = leftIndex + 1;
                        rightIndex < nodes.length;
                        rightIndex++) {
                    const left = nodes[leftIndex];
                    const right = nodes[rightIndex];
                    if (isIsolatedNode(left) || isIsolatedNode(right)) continue;
                    const dx = left.x - right.x;
                    const dy = left.y - right.y;
                    const distanceSquared = Math.max(
                        .00028,
                        dx * dx + dy * dy
                    );
                    const repulsion = .0000045 / distanceSquared;
                    forces[leftIndex].x += dx * repulsion;
                    forces[leftIndex].y += dy * repulsion;
                    forces[rightIndex].x -= dx * repulsion;
                    forces[rightIndex].y -= dy * repulsion;
                }
            }
            for (const edge of forceEdges) {
                const source = nodeByName.get(edge.source);
                const target = nodeByName.get(edge.target);
                if (!source || !target) continue;
                const dx = target.x - source.x;
                const dy = target.y - source.y;
                const distance = Math.max(.001, Math.hypot(dx, dy));
                const desired = source.cluster === target.cluster
                    ? .052 : .17;
                const spring = (distance - desired) * .012
                    * (.2 + .8 * Math.sqrt(
                        edge.people / maximumLayoutEdge
                    ));
                const forceX = dx / distance * spring;
                const forceY = dy / distance * spring;
                forces[source.rank].x += forceX;
                forces[source.rank].y += forceY;
                forces[target.rank].x -= forceX;
                forces[target.rank].y -= forceY;
            }
            nodes.forEach((node, index) => {
                if (isIsolatedNode(node)) return;
                const center = clusterCenters[node.cluster]
                    || {x: .5, y: .5};
                forces[index].x += (center.x - node.x) * .012;
                forces[index].y += (center.y - node.y) * .012;
                const cooling = 1 - iteration / 90;
                node.x = Math.max(-.35, Math.min(1.35,
                    node.x + Math.max(
                        -.012,
                        Math.min(.012, forces[index].x)
                    ) * cooling
                ));
                node.y = Math.max(-.35, Math.min(1.35,
                    node.y + Math.max(
                        -.012,
                        Math.min(.012, forces[index].y)
                    ) * cooling
                ));
            });
        }
        fitLayoutPositions(connectedNodes, .12, .13);
        isolatedNodes.forEach((node, index) => {
            const angle = -Math.PI / 2
                + index * Math.PI * 2 / Math.max(1, isolatedNodes.length);
            node.x = .5 + Math.cos(angle) * .4;
            node.y = .5 + Math.sin(angle) * .36;
        });
        nodes.forEach(node => {
            node.layouts.clusters = {x: node.x, y: node.y};
        });
        clustersReady = true;
    }
    function calculateForceLayout() {
        const positions = nodes.map((node, index) => {
            const radius = .06 + .36 * Math.sqrt((index + 1) / Math.max(1, nodes.length));
            const angle = index * goldenAngle;
            return {x: .5 + Math.cos(angle) * radius, y: .5 + Math.sin(angle) * radius};
        });
        for (let iteration = 0; iteration < 88; iteration++) {
            const forces = nodes.map(() => ({x: 0, y: 0}));
            for (let leftIndex = 0; leftIndex < nodes.length; leftIndex++) {
                for (let rightIndex = leftIndex + 1; rightIndex < nodes.length; rightIndex++) {
                    const left = positions[leftIndex];
                    const right = positions[rightIndex];
                    const dx = left.x - right.x;
                    const dy = left.y - right.y;
                    const squared = Math.max(.0003, dx * dx + dy * dy);
                    const repulsion = .0000034 / squared;
                    forces[leftIndex].x += dx * repulsion;
                    forces[leftIndex].y += dy * repulsion;
                    forces[rightIndex].x -= dx * repulsion;
                    forces[rightIndex].y -= dy * repulsion;
                }
            }
            for (const edge of forceEdges) {
                const source = nodeByName.get(edge.source);
                const target = nodeByName.get(edge.target);
                if (!source || !target) continue;
                const left = positions[source.rank];
                const right = positions[target.rank];
                const dx = right.x - left.x;
                const dy = right.y - left.y;
                const distance = Math.max(.001, Math.hypot(dx, dy));
                const weight = Math.sqrt(edge.people / maximumLayoutEdge);
                const desired = .055 + .13 * (1 - weight);
                const spring = (distance - desired) * (.008 + .014 * weight);
                const forceX = dx / distance * spring;
                const forceY = dy / distance * spring;
                forces[source.rank].x += forceX;
                forces[source.rank].y += forceY;
                forces[target.rank].x -= forceX;
                forces[target.rank].y -= forceY;
            }
            positions.forEach((position, index) => {
                forces[index].x += (.5 - position.x) * .006;
                forces[index].y += (.5 - position.y) * .006;
                const cooling = 1 - iteration / 110;
                position.x = Math.max(-.35, Math.min(1.35,
                    position.x + Math.max(-.014, Math.min(.014, forces[index].x)) * cooling
                ));
                position.y = Math.max(-.35, Math.min(1.35,
                    position.y + Math.max(-.014, Math.min(.014, forces[index].y)) * cooling
                ));
            });
        }
        fitLayoutPositions(positions, .085, .11);
        nodes.forEach((node, index) => {
            node.layouts.force = positions[index];
        });
    }
    calculateForceLayout();

    function calculateRadialLayout(focusName) {
        const focus = nodeByName.get(focusName) || nodes[0];
        if (!focus) return;
        const connected = (edges.filter(edge => edge.source === focus.name
            || edge.target === focus.name)).sort((left, right) => right.people - left.people);
        const neighborNames = connected.map(edge => edge.source === focus.name
            ? edge.target
            : edge.source);
        const neighborSet = new Set(neighborNames);
        focus.layouts.radial = {x: .5, y: .5};
        neighborNames.forEach((name, index) => {
            const ring = Math.floor(index / 18);
            const ringStart = ring * 18;
            const ringCount = Math.min(18, neighborNames.length - ringStart);
            const radius = Math.min(.34, .14 + ring * .085);
            const angle = -Math.PI / 2 + (index - ringStart) * Math.PI * 2 / Math.max(1, ringCount);
            nodeByName.get(name).layouts.radial = {
                x: .5 + Math.cos(angle) * radius,
                y: .5 + Math.sin(angle) * radius
            };
        });
        const outer = nodes.filter(node => node !== focus && !neighborSet.has(node.name));
        outer.forEach((node, index) => {
            const capacity = 54;
            const ring = Math.floor(index / capacity);
            const ringStart = ring * capacity;
            const ringCount = Math.min(capacity, outer.length - ringStart);
            const radius = Math.min(.4, .36 + ring * .02);
            const angle = -Math.PI / 2 + (index - ringStart) * Math.PI * 2 / Math.max(1, ringCount);
            node.layouts.radial = {
                x: .5 + Math.cos(angle) * radius,
                y: .5 + Math.sin(angle) * radius
            };
        });
    }

    const state = {
        width: 1,
        height: 1,
        scale: 1,
        panX: 0,
        panY: 0,
        edgeLimit: analyticsUi.networkEdgeLimit === 'all'
            ? edges.length
            : Number(analyticsUi.networkEdgeLimit) || 1000,
        labelLimit: Math.max(0, Math.min(150,
            Number(analyticsUi.networkLabelLimit) || 0)),
        palette: analyticsUi.networkPalette,
        customColor: analyticsUi.networkCustomColor,
        sizeMetric: analyticsUi.networkSizeMetric,
        layout: analyticsUi.networkLayout,
        resolution: analyticsUi.networkResolution,
        selected: null,
        selectedEdge: null,
        selectedCluster: null,
        hover: null,
        hoverEdge: null,
        dragging: false,
        moved: false,
        pointerX: 0,
        pointerY: 0
    };

    const palettes = {
        ocean: ['#4cc9f0', '#4895ef', '#4361ee', '#3a0ca3', '#72ddf7', '#64dfdf', '#48bfe3', '#5e60ce', '#5390d9', '#80ffdb', '#38bdf8', '#0ea5e9', '#0284c7', '#2563eb', '#1d4ed8', '#818cf8', '#6366f1', '#22d3ee', '#06b6d4', '#2dd4bf'],
        aurora: ['#64dfdf', '#80ffdb', '#72efdd', '#52b788', '#95d5b2', '#5390d9', '#6930c3', '#7400b8', '#b8f2e6', '#5e60ce', '#34d399', '#10b981', '#22c55e', '#84cc16', '#a3e635', '#14b8a6', '#06b6d4', '#8b5cf6', '#a855f7', '#d946ef'],
        sunset: ['#ff6b6b', '#ff9f1c', '#ffbf69', '#e76f51', '#f72585', '#b5179e', '#ff758f', '#f4a261', '#fb8500', '#ff4d6d', '#ef4444', '#f97316', '#f59e0b', '#eab308', '#fb7185', '#e11d48', '#c2410c', '#ea580c', '#d97706', '#fda4af'],
        neon: ['#00f5d4', '#00bbf9', '#9b5de5', '#f15bb5', '#fee440', '#39ff14', '#7df9ff', '#ff2079', '#b8ff00', '#8a2be2', '#22d3ee', '#38bdf8', '#a3e635', '#facc15', '#fb7185', '#e879f9', '#c084fc', '#2dd4bf', '#4ade80', '#f472b6'],
        mono: ['#f8fbff', '#e8f1f8', '#dbe7f2', '#ccdbe7', '#bfd0df', '#b1c5d5', '#a4bacd', '#96afc3', '#8aa5ba', '#7d9ab1', '#7190a8', '#65869f', '#587b96', '#4d718a', '#42677f', '#3a5d73', '#31536a', '#29495e', '#223f53', '#1a3447'],
        forest: ['#2dd4bf', '#14b8a6', '#0d9488', '#059669', '#10b981', '#22c55e', '#4ade80', '#84cc16', '#a3e635', '#65a30d', '#16a34a', '#15803d', '#166534', '#047857', '#0f766e', '#115e59', '#34d399', '#6ee7b7', '#bef264', '#d9f99d'],
        berry: ['#f472b6', '#ec4899', '#db2777', '#be185d', '#fb7185', '#f43f5e', '#e11d48', '#c026d3', '#a855f7', '#9333ea', '#7e22ce', '#8b5cf6', '#6366f1', '#4f46e5', '#818cf8', '#c084fc', '#e879f9', '#f0abfc', '#fda4af', '#d946ef']
    };
    const metricLabels = {
        people: 'unique applicants',
        applications: 'applications',
        firstPriorities: 'first priorities',
        programs: 'programs',
        strength: 'connection strength'
    };
    const paletteColor = node => isIsolatedNode(node)
        ? '#7897ad'
        : state.palette === 'custom'
            ? state.customColor
            : palettes[state.palette][
                (node.cluster >= 0 ? node.cluster : node.rank)
                    % palettes[state.palette].length
            ];
    const colorWithAlpha = (color, alpha) => {
        const normalized = String(color || '#55b5fa').replace('#', '');
        const value = Number.parseInt(normalized, 16);
        const red = normalized.length === 6 ? value >> 16 & 255 : 85;
        const green = normalized.length === 6 ? value >> 8 & 255 : 181;
        const blue = normalized.length === 6 ? value & 255 : 250;
        return `rgba(${red},${green},${blue},${alpha})`;
    };
    const clusterSummary = root.querySelector('[data-all-network-cluster-summary]');
    const legend = root.querySelector('[data-all-network-legend]');
    const legendContent = root.querySelector('[data-all-network-legend-content]');
    function renderClusterLegend() {
        if (!clustersReady) {
            clusterSummary.textContent = `${format(connectedNodes.length)} linked universities; Leiden clusters are calculated when the Clusters layout is selected.`;
            legendContent.innerHTML = isolatedNames.size
                ? `<span class="all-network-legend-isolates"><i></i><span>No links in selected period</span><strong>${format(isolatedNames.size)}</strong></span>`
                : '';
            return;
        }
        const meaningfulClusterIndexes = clusterGroups
            .map((group, index) => group.some(node => !isIsolatedNode(node))
                ? index
                : null)
            .filter(Number.isInteger);
        const selectedGroup = Number.isInteger(state.selectedCluster)
            ? clusterGroups[state.selectedCluster]
            : null;
        const selectedPrefix = selectedGroup
            ? `Community ${meaningfulClusterIndexes.indexOf(state.selectedCluster) + 1}: ${format(selectedGroup.length)} universities selected | `
            : '';
        const isolatedSuffix = isolatedNames.size
            ? ` | ${format(isolatedNames.size)} ${isolatedNames.size === 1 ? 'university has' : 'universities have'} no links in the selected period`
            : '';
        clusterSummary.textContent = `${selectedPrefix}${format(meaningfulClusterIndexes.length)} Leiden communities${isolatedSuffix} | Modularity quality ${leidenQuality.toFixed(3)} | gamma = ${state.resolution.toFixed(1)} | base seed ${leidenBaseSeed} | best seed ${leidenSeed} | ${leidenIterations} iteration(s)`;
        root.dataset.leidenCommunities = String(meaningfulClusterIndexes.length);
        root.dataset.leidenRawCommunities = String(hubs.length);
        root.dataset.leidenInputUniversities = String(connectedNodes.length);
        root.dataset.leidenIsolatedUniversities = String(isolatedNames.size);
        root.dataset.leidenResolution = state.resolution.toFixed(1);
        root.dataset.leidenQuality = leidenQuality.toFixed(6);
        root.dataset.leidenLevels = String(leidenLevels);
        root.dataset.leidenIterations = String(leidenIterations);
        root.dataset.leidenBaseSeed = String(leidenBaseSeed);
        root.dataset.leidenSeed = String(leidenSeed);
        root.dataset.leidenValidated = String(
            Object.values(leidenDiagnostics).every(Boolean)
        );
        const communityLegend = meaningfulClusterIndexes.map((cluster, position) => {
            const hub = hubs[cluster];
            const color = state.palette === 'custom'
                ? state.customColor
                : palettes[state.palette][cluster % palettes[state.palette].length];
            const groupSize = clusterGroups[cluster]?.length || 0;
            const selected = state.selectedCluster === cluster;
            return `<button type="button" class="all-network-legend-item${selected ? ' is-selected' : ''}" data-all-network-cluster="${cluster}" aria-pressed="${selected}" title="Select Leiden community ${position + 1}, represented by ${escapeHtml(hub.name)}; ${format(groupSize)} universities; ${leidenLevels} aggregation level(s), ${leidenStarts} deterministic start(s)"><i style="color:${color};background:${color}"></i><span>${escapeHtml(shortLabel(hub.name, 24))}</span><strong>${format(groupSize)}</strong></button>`;
        }).join('');
        const isolatedLegend = isolatedNames.size
            ? `<span class="all-network-legend-isolates" title="These universities have no applicant-overlap links after applying the selected university and date filters."><i></i><span>No links in selected period</span><strong>${format(isolatedNames.size)}</strong></span>`
            : '';
        legendContent.innerHTML = communityLegend + isolatedLegend;
    }

    const metricMaximum = metric => Math.max(1,
        ...nodes.map(node => Number(node[metric]) || 0));
    const nodeRadius = node => 2.8 + 7.2 * Math.sqrt(
        (Number(node[state.sizeMetric]) || 0) / metricMaximum(state.sizeMetric)
    );
    const nodeLayer = node => {
        if (node.name === state.selected) return 4;
        if (state.selectedEdge
                && (state.selectedEdge.source === node.name
                    || state.selectedEdge.target === node.name)) return 3;
        if (node.name === state.hover) return 2;
        if (state.selected
                && edgeLookup.get(state.selected)?.has(node.name)) return 1;
        return 0;
    };
    const orderedNodes = () => [...nodes].sort((left, right) =>
        nodeLayer(left) - nodeLayer(right)
        || nodeRadius(left) - nodeRadius(right)
        || right.rank - left.rank
    );
    const incidentEdges = name => edges.filter(edge =>
        edge.source === name || edge.target === name
    );
    const percent = (value, total) => total > 0
        ? `${(value * 100 / total).toFixed(value * 100 / total >= 10 ? 1 : 2)}%`
        : '—';

    function edgeTrendMarkup(edge) {
        const daily = edge.daily || [];
        if (!daily.length) return '<p class="muted">No daily overlap data.</p>';
        const maximum = Math.max(1, ...daily.map(row => Number(row.people) || 0));
        const previous = Number(daily[daily.length - 2]?.people) || 0;
        const latest = Number(daily[daily.length - 1]?.people) || 0;
        const change = previous > 0 ? (latest - previous) * 100 / previous : null;
        const trendClass = change === null || change === 0
            ? 'is-flat'
            : change > 0 ? 'is-up' : 'is-down';
        const trendText = change === null
            ? '—'
            : `${change > 0 ? '↑' : change < 0 ? '↓' : '→'} ${Math.abs(change).toFixed(1)}%`;
        return `<div class="all-network-trend-head"><span>New shared applicants by day</span><strong class="${trendClass}">${trendText}</strong></div>
            <div class="all-network-trend-bars">${daily.map(row => {
                const height = 8 + 42 * (Number(row.people) || 0) / maximum;
                return `<i style="height:${height}px" title="${escapeHtml(row.date)}: ${format(row.people)}"></i>`;
            }).join('')}</div>
            <div class="all-network-trend-range"><span>${escapeHtml(daily[0].date)}</span><span>${escapeHtml(daily[daily.length - 1].date)}</span></div>`;
    }

    function updateDetails() {
        if (state.selectedEdge) {
            const edge = state.selectedEdge;
            const source = nodeByName.get(edge.source);
            const target = nodeByName.get(edge.target);
            details.innerHTML = `<span class="competition-panel-eyebrow">Selected connection</span>
                <h4>${escapeHtml(edge.source)} ↔ ${escapeHtml(edge.target)}</h4>
                <div class="all-network-kpis">
                    <div><strong>${format(edge.people)}</strong><span>unique shared applicants</span></div>
                    <div><strong>${percent(edge.people, source?.people || 0)}</strong><span>of ${escapeHtml(shortLabel(edge.source, 30))}</span></div>
                    <div><strong>${percent(edge.people, target?.people || 0)}</strong><span>of ${escapeHtml(shortLabel(edge.target, 30))}</span></div>
                </div>
                <h5>First priorities among shared applicants</h5>
                <div class="all-network-priority-row"><span>${escapeHtml(shortLabel(edge.source, 38))}</span><strong>${format(edge.sourceFirstPriorities)}</strong></div>
                <div class="all-network-priority-row"><span>${escapeHtml(shortLabel(edge.target, 38))}</span><strong>${format(edge.targetFirstPriorities)}</strong></div>
                <h5>All shared specialities (${format(edge.directions.length)})</h5>
                <div class="all-network-speciality-scroll"><ol>${edge.directions.map(direction => `<li title="${escapeHtml(direction.speciality)}">${escapeHtml(shortLabel(direction.speciality, 48))}<br><strong>${format(direction.people)} shared applicants</strong></li>`).join('') || '<li>No common speciality data.</li>'}</ol></div>
                <h5>Overlap dynamics</h5>
                ${edgeTrendMarkup(edge)}`;
            return;
        }
        if (Number.isInteger(state.selectedCluster)) {
            const group = clusterGroups[state.selectedCluster] || [];
            const groupNames = new Set(group.map(node => node.name));
            const internalEdges = edges.filter(edge => groupNames.has(edge.source)
                && groupNames.has(edge.target));
            const internalWeight = internalEdges.reduce((sum, edge) => sum + edge.people, 0);
            details.innerHTML = `<span class="competition-panel-eyebrow">Selected Leiden community</span>
                <h4>Community ${clusterGroups.slice(0, state.selectedCluster + 1).filter(candidate => candidate.some(item => !isIsolatedNode(item))).length}</h4>
                <p class="muted">Represented by ${escapeHtml(hubs[state.selectedCluster]?.name || '')}</p>
                <div class="all-network-kpis is-node">
                    <div><strong>${format(group.length)}</strong><span>universities</span></div>
                    <div><strong>${format(internalEdges.length)}</strong><span>internal links</span></div>
                    <div><strong>${format(internalWeight)}</strong><span>internal link weight</span></div>
                </div>
                <h5>Universities in this community</h5>
                <div class="all-network-university-list">${group.map(node => `
                    <button type="button" data-all-network-select="${escapeHtml(node.name)}" title="Select ${escapeHtml(node.name)}">
                        <span>${escapeHtml(shortLabel(node.name, 48))}</span>
                        <strong>${format(node.strength)} connection strength</strong>
                    </button>`).join('')}</div>`;
            return;
        }
        if (!state.selected) {
            details.innerHTML = `<span class="competition-panel-eyebrow">Complete network</span>
                <h4>${format(nodes.length)} universities</h4>
                <p class="muted">Select a university here or click its node in the graph.</p>
                <h5>Universities by connection strength</h5>
                <div class="all-network-university-list">${nodes.map(node => `
                    <button type="button" data-all-network-select="${escapeHtml(node.name)}" title="Select ${escapeHtml(node.name)}">
                        <span>${escapeHtml(shortLabel(node.name, 48))}</span>
                        <strong>${format(node.strength)} total shared applicants</strong>
                    </button>`).join('')}</div>`;
            return;
        }
        const node = nodeByName.get(state.selected);
        const related = incidentEdges(state.selected)
            .sort((left, right) => right.people - left.people);
        details.innerHTML = `<span class="competition-panel-eyebrow">Selected university</span>
            <h4>${escapeHtml(state.selected)}</h4>
            <div class="all-network-kpis is-node">
                <div><strong>${format(node?.people || 0)}</strong><span>unique applicants</span></div>
                <div><strong>${format(node?.applications || 0)}</strong><span>applications</span></div>
                <div><strong>${format(node?.firstPriorities || 0)}</strong><span>first priorities</span></div>
                <div><strong>${format(node?.programs || 0)}</strong><span>programs</span></div>
            </div>
            <p><strong>${format(related.length)}</strong> connections in the selected period</p>
            <h5>Strongest competitors</h5>
            <div class="all-network-university-list">${related.map(edge => {
                const name = edge.source === state.selected ? edge.target : edge.source;
                return `<button type="button" data-all-network-select="${escapeHtml(name)}" title="Select ${escapeHtml(name)}">
                    <span>${escapeHtml(shortLabel(name, 48))}</span>
                    <strong>${format(edge.people)} common applicants</strong>
                </button>`;
            }).join('') || '<p class="muted">No overlap links in the active filters.</p>'}</div>`;
    }

    function applyLayout(layout, focusName = null) {
        state.layout = layout;
        if (layout === 'clusters' && !clustersReady) {
            calculateClusterLayout(state.resolution);
            renderClusterLegend();
        }
        if (layout === 'radial') calculateRadialLayout(focusName || state.selected || nodes[0]?.name);
        for (const node of nodes) {
            const position = node.layouts[layout]
                || node.layouts.clusters
                || {x: .5, y: .5};
            node.x = position.x;
            node.y = position.y;
        }
        state.scale = 1;
        state.panX = 0;
        state.panY = 0;
        draw();
    }

    function visibleEdges() {
        if (state.selected) return incidentEdges(state.selected);
        const limited = edges.slice(0, Math.min(edges.length, state.edgeLimit));
        if (!Number.isInteger(state.selectedCluster)) return limited;
        const internal = edges.filter(edge => {
            const source = nodeByName.get(edge.source);
            const target = nodeByName.get(edge.target);
            return source?.cluster === state.selectedCluster
                && target?.cluster === state.selectedCluster;
        });
        const internalKeys = new Set(internal.map(edge => edge.key));
        return [...internal, ...limited.filter(edge => !internalKeys.has(edge.key))];
    }

    function edgeGeometry(edge) {
        const source = nodeByName.get(edge.source);
        const target = nodeByName.get(edge.target);
        if (!source || !target) return null;
        const sourceX = source.x * state.width;
        const sourceY = source.y * state.height;
        const targetX = target.x * state.width;
        const targetY = target.y * state.height;
        const dx = targetX - sourceX;
        const dy = targetY - sourceY;
        const distance = Math.max(1, Math.hypot(dx, dy));
        const direction = ((source.rank + target.rank) % 2 ? 1 : -1);
        const bend = Math.min(24, distance * .075) * direction / state.scale;
        return {
            source,
            target,
            sourceX,
            sourceY,
            targetX,
            targetY,
            controlX: (sourceX + targetX) / 2 - dy / distance * bend,
            controlY: (sourceY + targetY) / 2 + dx / distance * bend
        };
    }

    function draw() {
        const context = canvas.getContext('2d');
        context.clearRect(0, 0, state.width, state.height);
        context.save();
        context.translate(state.panX, state.panY);
        context.scale(state.scale, state.scale);

        const activeEdges = visibleEdges();
        const clusterFocused = Number.isInteger(state.selectedCluster);
        const relatedNames = new Set();
        if (state.selected) {
            relatedNames.add(state.selected);
            for (const edge of activeEdges) {
                relatedNames.add(edge.source);
                relatedNames.add(edge.target);
            }
        }
        if (state.selectedEdge) {
            relatedNames.add(state.selectedEdge.source);
            relatedNames.add(state.selectedEdge.target);
        }
        const maximumEdge = Math.max(1, ...activeEdges.map(edge => edge.people));
        context.lineCap = 'round';
        for (const edge of activeEdges) {
            const geometry = edgeGeometry(edge);
            if (!geometry) continue;
            const selected = state.selectedEdge?.key === edge.key;
            const hovered = state.hoverEdge?.key === edge.key;
            const sourceInCluster = clusterFocused
                && geometry.source.cluster === state.selectedCluster;
            const targetInCluster = clusterFocused
                && geometry.target.cluster === state.selectedCluster;
            const internalClusterEdge = sourceInCluster && targetInCluster;
            const touchesCluster = sourceInCluster || targetInCluster;
            const dimmed = state.selectedEdge && !selected;
            context.beginPath();
            context.moveTo(geometry.sourceX, geometry.sourceY);
            context.quadraticCurveTo(
                geometry.controlX,
                geometry.controlY,
                geometry.targetX,
                geometry.targetY
            );
            context.lineWidth = ((selected ? 2.1 : hovered ? 1.5 : .25)
                + 2.5 * Math.sqrt(edge.people / maximumEdge))
                / Math.max(1, state.scale);
            context.strokeStyle = selected
                ? '#ffc85c'
                : hovered
                    ? '#f4fbff'
                    : dimmed
                        ? 'rgba(85,181,250,.025)'
                        : clusterFocused
                            ? internalClusterEdge
                                ? colorWithAlpha(paletteColor(geometry.source), .72)
                                : touchesCluster
                                    ? colorWithAlpha(paletteColor(geometry.source), .055)
                                    : 'rgba(85,181,250,.012)'
                            : state.selected
                                ? colorWithAlpha(paletteColor(geometry.source), .76)
                                : colorWithAlpha(paletteColor(geometry.source), .115);
            if (selected || hovered) {
                context.shadowColor = selected ? '#ffc85c' : '#72c9ff';
                context.shadowBlur = 10 / state.scale;
            }
            context.stroke();
            context.shadowBlur = 0;
        }

        for (const node of orderedNodes()) {
            const outsideSelectedCluster = clusterFocused
                && node.cluster !== state.selectedCluster;
            const dimmed = ((state.selected || state.selectedEdge)
                && !relatedNames.has(node.name)) || outsideSelectedCluster;
            const selected = node.name === state.selected;
            const hovered = node.name === state.hover;
            const endpoint = state.selectedEdge
                && (state.selectedEdge.source === node.name
                    || state.selectedEdge.target === node.name);
            const radius = nodeRadius(node) / Math.max(1, state.scale);
            context.beginPath();
            context.arc(
                node.x * state.width,
                node.y * state.height,
                selected ? radius * 1.75 : hovered || endpoint ? radius * 1.35 : radius,
                0,
                Math.PI * 2
            );
            const baseColor = paletteColor(node);
            if (selected || hovered || endpoint) {
                context.shadowColor = selected || endpoint ? '#fff1bd' : baseColor;
                context.shadowBlur = selected ? 18 / state.scale : 12 / state.scale;
            } else {
                context.shadowBlur = 0;
            }
            context.fillStyle = selected
                ? '#ffc85c'
                : endpoint
                    ? '#ffe29a'
                    : hovered
                        ? '#f4fbff'
                        : dimmed ? colorWithAlpha(baseColor, .07) : baseColor;
            context.fill();
            if (!dimmed) {
                context.strokeStyle = selected || endpoint
                    ? '#fff1bd'
                    : colorWithAlpha(baseColor, .9);
                context.lineWidth = 1.15 / state.scale;
                context.stroke();
            }
            context.shadowBlur = 0;
        }

        const labels = nodes.filter(node =>
            node.name === state.selected
            || node.name === state.hover
            || state.selectedEdge?.source === node.name
            || state.selectedEdge?.target === node.name
            || (clusterFocused
                && node.cluster === state.selectedCluster
                && (node === hubs[state.selectedCluster]
                    || (state.scale >= 1.8 && nodeRadius(node) >= 5)))
            || (state.scale >= 2.2 && node.rank < state.labelLimit)
        ).sort((left, right) =>
            nodeLayer(left) - nodeLayer(right)
            || right.rank - left.rank
        );
        context.font = `${11 / state.scale}px system-ui, sans-serif`;
        context.textBaseline = 'middle';
        for (const node of labels) {
            context.fillStyle = node.name === state.selected ? '#fff1bd' : '#e7f3ff';
            context.fillText(
                shortLabel(node.name, analyticsUi.fullLabels ? 64 : 34),
                node.x * state.width + (nodeRadius(node) + 5) / state.scale,
                node.y * state.height
            );
        }
        context.restore();
    }

    function resize() {
        const box = viewport.getBoundingClientRect();
        const ratio = Math.min(2, window.devicePixelRatio || 1);
        state.width = Math.max(1, Math.round(box.width));
        state.height = Math.max(1, Math.round(box.height));
        canvas.width = Math.round(state.width * ratio);
        canvas.height = Math.round(state.height * ratio);
        canvas.style.width = `${state.width}px`;
        canvas.style.height = `${state.height}px`;
        const context = canvas.getContext('2d');
        context.setTransform(ratio, 0, 0, ratio, 0, 0);
        draw();
    }

    function pointerPosition(event) {
        const box = canvas.getBoundingClientRect();
        return {x: event.clientX - box.left, y: event.clientY - box.top};
    }

    function worldPosition(screenX, screenY) {
        return {
            x: (screenX - state.panX) / state.scale,
            y: (screenY - state.panY) / state.scale
        };
    }

    function hitNode(screenX, screenY) {
        const world = worldPosition(screenX, screenY);
        for (const node of [...orderedNodes()].reverse()) {
            const distance = Math.hypot(
                world.x - node.x * state.width,
                world.y - node.y * state.height
            );
            const limit = nodeRadius(node) / Math.max(1, state.scale)
                + 7 / state.scale;
            if (distance <= limit) return node;
        }
        return null;
    }

    function hitEdge(screenX, screenY) {
        const world = worldPosition(screenX, screenY);
        let found = null;
        let best = 8 / state.scale;
        for (const edge of [...visibleEdges()].reverse()) {
            const geometry = edgeGeometry(edge);
            if (!geometry) continue;
            let previousX = geometry.sourceX;
            let previousY = geometry.sourceY;
            for (let step = 1; step <= 18; step++) {
                const t = step / 18;
                const inverse = 1 - t;
                const x = inverse * inverse * geometry.sourceX
                    + 2 * inverse * t * geometry.controlX
                    + t * t * geometry.targetX;
                const y = inverse * inverse * geometry.sourceY
                    + 2 * inverse * t * geometry.controlY
                    + t * t * geometry.targetY;
                const dx = x - previousX;
                const dy = y - previousY;
                const lengthSquared = Math.max(.001, dx * dx + dy * dy);
                const projection = Math.max(0, Math.min(1,
                    ((world.x - previousX) * dx + (world.y - previousY) * dy)
                        / lengthSquared
                ));
                const distance = Math.hypot(
                    world.x - (previousX + projection * dx),
                    world.y - (previousY + projection * dy)
                );
                if (distance < best) {
                    best = distance;
                    found = edge;
                }
                previousX = x;
                previousY = y;
            }
        }
        return found;
    }

    function selectNode(node, center = false) {
        if (Number.isInteger(state.selectedCluster)) {
            state.selectedCluster = null;
            renderClusterLegend();
        }
        state.selected = node ? node.name : null;
        state.selectedEdge = null;
        state.hover = node ? node.name : null;
        state.hoverEdge = null;
        if (node && state.layout === 'radial') applyLayout('radial', node.name);
        if (node && center) {
            state.scale = Math.max(1.8, state.scale);
            state.panX = state.width / 2 - node.x * state.width * state.scale;
            state.panY = state.height / 2 - node.y * state.height * state.scale;
        }
        updateDetails();
        draw();
    }

    function selectEdge(edge) {
        if (edge && Number.isInteger(state.selectedCluster)) {
            state.selectedCluster = null;
            renderClusterLegend();
        }
        state.selectedEdge = edge || null;
        state.selected = null;
        state.hover = null;
        state.hoverEdge = edge || null;
        updateDetails();
        draw();
    }

    canvas.addEventListener('wheel', event => {
        event.preventDefault();
        const point = pointerPosition(event);
        const world = worldPosition(point.x, point.y);
        const nextScale = Math.max(.55, Math.min(8,
            state.scale * (event.deltaY < 0 ? 1.13 : 1 / 1.13)
        ));
        state.panX = point.x - world.x * nextScale;
        state.panY = point.y - world.y * nextScale;
        state.scale = nextScale;
        draw();
    }, {passive: false});
    canvas.addEventListener('pointerdown', event => {
        const point = pointerPosition(event);
        state.dragging = true;
        state.moved = false;
        state.pointerX = point.x;
        state.pointerY = point.y;
        viewport.classList.add('is-dragging');
        canvas.setPointerCapture(event.pointerId);
    });
    canvas.addEventListener('pointermove', event => {
        const point = pointerPosition(event);
        if (state.dragging) {
            const dx = point.x - state.pointerX;
            const dy = point.y - state.pointerY;
            if (Math.abs(dx) + Math.abs(dy) > 2) state.moved = true;
            state.panX += dx;
            state.panY += dy;
            state.pointerX = point.x;
            state.pointerY = point.y;
            tooltip.hidden = true;
            draw();
            return;
        }
        const node = hitNode(point.x, point.y);
        const edge = node ? null : hitEdge(point.x, point.y);
        const hoverName = node ? node.name : null;
        const hoverEdgeKey = edge ? edge.key : null;
        if (hoverName !== state.hover
                || hoverEdgeKey !== state.hoverEdge?.key) {
            state.hover = hoverName;
            state.hoverEdge = edge;
            draw();
        }
        if (node || edge) {
            tooltip.hidden = false;
            tooltip.style.left = `${Math.min(state.width - 330, point.x + 13)}px`;
            tooltip.style.top = `${Math.max(8, point.y - 12)}px`;
            if (edge) {
                tooltip.textContent = `${edge.source} ↔ ${edge.target}: ${format(edge.people)} unique shared applicants`;
            } else {
                const selectedEdge = state.selected && state.selected !== node.name
                    ? edgeLookup.get(state.selected)?.get(node.name)
                    : null;
                tooltip.textContent = selectedEdge
                    ? `${node.name}: ${format(selectedEdge.people)} ${selectedEdge.people === 1 ? 'common applicant' : 'common applicants'} with ${state.selected}`
                    : isIsolatedNode(node)
                        ? `${node.name}: ${format(node[state.sizeMetric] || 0)} ${metricLabels[state.sizeMetric]}; no links in selected period`
                        : `${node.name}: ${format(node[state.sizeMetric] || 0)} ${metricLabels[state.sizeMetric]}; community ${node.cluster + 1}`;
            }
        } else {
            tooltip.hidden = true;
        }
    });
    const finishPointer = event => {
        if (!state.dragging) return;
        state.dragging = false;
        viewport.classList.remove('is-dragging');
        if (!state.moved) {
            const point = pointerPosition(event);
            const node = hitNode(point.x, point.y);
            if (node) selectNode(node);
            else selectEdge(hitEdge(point.x, point.y));
        }
    };
    canvas.addEventListener('pointerup', finishPointer);
    canvas.addEventListener('pointercancel', finishPointer);
    canvas.addEventListener('pointerleave', () => {
        if (!state.dragging) {
            state.hover = null;
            state.hoverEdge = null;
            tooltip.hidden = true;
            draw();
        }
    });

    const search = root.querySelector('[data-all-network-search]');
    details.addEventListener('click', event => {
        const button = event.target.closest('[data-all-network-select]');
        if (!button || !details.contains(button)) return;
        const node = nodeByName.get(button.dataset.allNetworkSelect || '');
        if (!node) return;
        search.value = node.name;
        selectNode(node, true);
    });
    const findUniversity = () => {
        const requested = search.value.trim().toLocaleLowerCase();
        const node = nodes.find(item => item.name.toLocaleLowerCase() === requested)
            || nodes.find(item => item.name.toLocaleLowerCase().startsWith(requested))
            || nodes.find(item => item.name.toLocaleLowerCase().includes(requested));
        if (!requested || !node) {
            search.setCustomValidity('Select a university from the list.');
            search.reportValidity();
            return;
        }
        search.setCustomValidity('');
        search.value = node.name;
        selectNode(node, true);
    };
    root.querySelector('[data-all-network-find]').addEventListener('click', findUniversity);
    search.addEventListener('keydown', event => {
        if (event.key === 'Enter') {
            event.preventDefault();
            findUniversity();
        }
    });
    root.querySelector('[data-all-network-edge-limit]').addEventListener('change', event => {
        analyticsUi.networkEdgeLimit = event.target.value;
        state.edgeLimit = event.target.value === 'all'
            ? edges.length
            : Number(event.target.value) || 1000;
        state.selectedEdge = null;
        updateDetails();
        draw();
    });
    root.querySelector('[data-all-network-size]').addEventListener('change', event => {
        state.sizeMetric = event.target.value;
        analyticsUi.networkSizeMetric = state.sizeMetric;
        updateDetails();
        draw();
    });
    const labelLimitInput = root.querySelector('[data-all-network-label-limit]');
    const labelLimitValue = root.querySelector(
        '[data-all-network-label-limit-value]'
    );
    labelLimitInput.addEventListener('input', event => {
        state.labelLimit = Math.max(0, Math.min(150,
            Number(event.target.value) || 0));
        analyticsUi.networkLabelLimit = state.labelLimit;
        labelLimitValue.textContent = String(state.labelLimit);
        draw();
    });
    const layoutSelect = root.querySelector('[data-all-network-layout]');
    const resolutionInput = root.querySelector('[data-all-network-resolution]');
    const resolutionValue = root.querySelector('[data-all-network-resolution-value]');
    const seedInput = root.querySelector('[data-all-network-seed]');
    const randomnessInput = root.querySelector('[data-all-network-randomness]');
    layoutSelect.addEventListener('change', event => {
        analyticsUi.networkLayout = event.target.value;
        applyLayout(event.target.value, state.selected);
    });
    const refreshLeiden = () => {
        state.selectedCluster = null;
        calculateClusterLayout(state.resolution);
        renderClusterLegend();
        applyLayout(state.layout, state.selected);
    };
    resolutionInput.addEventListener('input', event => {
        resolutionValue.textContent = Number(event.target.value).toFixed(1);
    });
    resolutionInput.addEventListener('change', event => {
        state.resolution = Math.max(
            .5,
            Math.min(2, Number(event.target.value) || 1)
        );
        analyticsUi.networkResolution = state.resolution;
        resolutionValue.textContent = state.resolution.toFixed(1);
        refreshLeiden();
    });
    seedInput.addEventListener('change', event => {
        analyticsUi.networkSeed = Math.max(
            0,
            Math.min(4294967295, Number(event.target.value) || 0)
        ) >>> 0;
        event.target.value = String(analyticsUi.networkSeed);
        refreshLeiden();
    });
    randomnessInput.addEventListener('change', event => {
        analyticsUi.networkRandomness = Math.max(
            0,
            Math.min(1, Number(event.target.value) || 0)
        );
        event.target.value = String(analyticsUi.networkRandomness);
        refreshLeiden();
    });
    const paletteSelect = root.querySelector('[data-all-network-palette]');
    const customColor = root.querySelector('[data-all-network-custom-color]');
    paletteSelect.addEventListener('change', event => {
        state.palette = event.target.value;
        analyticsUi.networkPalette = state.palette;
        renderClusterLegend();
        draw();
    });
    customColor.addEventListener('input', event => {
        state.customColor = event.target.value;
        state.palette = 'custom';
        analyticsUi.networkCustomColor = state.customColor;
        analyticsUi.networkPalette = state.palette;
        paletteSelect.value = 'custom';
        renderClusterLegend();
        draw();
    });
    legend.addEventListener('click', event => {
        const toggle = event.target.closest('[data-all-network-legend-toggle]');
        if (toggle) {
            analyticsUi.networkLegendCollapsed = !analyticsUi.networkLegendCollapsed;
            legend.classList.toggle(
                'is-collapsed',
                analyticsUi.networkLegendCollapsed
            );
            toggle.setAttribute(
                'aria-expanded',
                String(!analyticsUi.networkLegendCollapsed)
            );
            return;
        }
        const button = event.target.closest('[data-all-network-cluster]');
        if (!button || !legend.contains(button)) return;
        const cluster = Number(button.dataset.allNetworkCluster);
        if (!Number.isInteger(cluster) || !clusterGroups[cluster]) return;
        state.selectedCluster = state.selectedCluster === cluster
            ? null
            : cluster;
        state.selected = null;
        state.selectedEdge = null;
        state.hover = null;
        state.hoverEdge = null;
        search.value = '';
        tooltip.hidden = true;
        renderClusterLegend();
        updateDetails();
        draw();
    });
    root.querySelector('[data-all-network-reset]').addEventListener('click', () => {
        state.scale = 1;
        state.panX = 0;
        state.panY = 0;
        state.selected = null;
        state.selectedEdge = null;
        state.selectedCluster = null;
        state.hover = null;
        state.hoverEdge = null;
        search.value = '';
        renderClusterLegend();
        updateDetails();
        draw();
    });

    allUniversityNetworkObserver = new ResizeObserver(resize);
    allUniversityNetworkObserver.observe(viewport);
    renderClusterLegend();
    updateDetails();
    applyLayout(state.layout);
    resize();
    allUniversityNetworkRenderer = {
        refreshLabels: draw
    };
}
function openAnalyticsApplicants(title, candidates) {
    const applicants = candidates
        .map(candidate => ({
            ...candidate,
            person: peopleById.get(candidate.id)
        }))
        .filter(candidate => candidate.person);
    const pageSize = 100;
    let visible = applicants;
    let page = 0;
    const dialog = document.querySelector('#details');
    const body = document.querySelector('#detailBody');
    document.querySelector('#detailName').textContent = title;
    document.querySelector('#detailMeta').textContent =
        `${format(applicants.length)} applicants under the current Analytics filters`;
    body.innerHTML = `
        <label class="nmt-applicant-search">
            <span>Search applicants</span>
            <input type="search" data-analytics-applicant-search
                   placeholder="Name or score" autocomplete="off">
        </label>
        <div class="nmt-applicant-list" data-analytics-applicant-list></div>
        <div class="analytics-applicant-pagination"
             data-analytics-applicant-pagination></div>`;
    const list = body.querySelector('[data-analytics-applicant-list]');
    const pagination = body.querySelector(
        '[data-analytics-applicant-pagination]'
    );
    const renderPage = () => {
        const pages = Math.ceil(visible.length / pageSize);
        page = Math.min(page, Math.max(0, pages - 1));
        const start = page * pageSize;
        const pageApplicants = visible.slice(start, start + pageSize);
        list.innerHTML = pageApplicants.length
            ? pageApplicants.map(candidate => {
                const metric = candidate.perfectScores != null
                    ? `${candidate.perfectScores} ${candidate.perfectScores === 1 ? 'subject' : 'subjects'} &times; 200`
                    : `${format(candidate.applications)} matching application(s)`;
                return `
                    <button type="button" class="nmt-applicant-row"
                            data-analytics-applicant-id="${candidate.id}">
                        <span>
                            <strong>${escapeHtml(candidate.person.name)}</strong>
                            <small>${escapeHtml(candidate.person.scorePreview || 'No score preview')}</small>
                        </span>
                        <span class="pill">${metric}</span>
                    </button>`;
            }).join('')
            : '<p class="muted">No applicants match this search.</p>';
        pagination.innerHTML = visible.length > pageSize ? `
            <span>Showing ${format(start + 1)}&ndash;${format(
                Math.min(start + pageSize, visible.length)
            )} of ${format(visible.length)}</span>
            <button type="button" data-analytics-applicant-page="previous"
                    ${page === 0 ? 'disabled' : ''}>Previous</button>
            <button type="button" data-analytics-applicant-page="next"
                    ${page >= pages - 1 ? 'disabled' : ''}>Next</button>` : '';
    };
    const renderList = query => {
        const normalized = String(query || '').trim().toLocaleLowerCase('uk-UA');
        visible = normalized
            ? applicants.filter(candidate => [
                candidate.person.name,
                candidate.person.scorePreview
            ].some(value => String(value || '')
                .toLocaleLowerCase('uk-UA').includes(normalized)))
            : applicants;
        page = 0;
        renderPage();
    };
    renderList('');
    let searchTimer;
    body.querySelector('[data-analytics-applicant-search]')
        .addEventListener('input', event => {
            clearTimeout(searchTimer);
            searchTimer = setTimeout(() => renderList(event.target.value), 100);
        });
    pagination.addEventListener('click', event => {
        const button = event.target.closest('[data-analytics-applicant-page]');
        if (!button) return;
        page += button.dataset.analyticsApplicantPage === 'next' ? 1 : -1;
        renderPage();
    });
    list.addEventListener('click', event => {
        const button = event.target.closest('[data-analytics-applicant-id]');
        if (!button) return;
        dialog.close();
        openPerson(peopleById.get(Number(button.dataset.analyticsApplicantId)));
    });
    dialog.showModal();
}

function openAnalyticsDrilldown(kind, key) {
    const view = activeAnalyticsView || {};
    let title;
    let candidates;
    switch (kind) {
        case 'university':
            title = `University ranking В· ${key}`;
            candidates = view.universityApplicants?.get(key) || [];
            break;
        case 'speciality':
            title = `Speciality ranking В· ${key}`;
            candidates = view.specialityApplicants?.get(key) || [];
            break;
        case 'competition-score':
            title = `Competition score В· ${key}`;
            candidates = view.competitionScoreApplicants?.get(key) || [];
            break;
        case 'nmt-average':
            title = `Average NMT score В· ${key}`;
            candidates = view.nmtAverageApplicants?.get(key) || [];
            break;
        case 'nmt-perfect': {
            const threshold = Number(key);
            title = `NMT 200 scores В· at least ${threshold} ${threshold === 1 ? 'subject' : 'subjects'}`;
            candidates = view.nmtPerfectApplicants?.get(threshold) || [];
            break;
        }
        case 'priority':
            title = `Priority distribution В· Priority ${key}`;
            candidates = view.priorityApplicants?.get(key) || [];
            break;
        default:
            return;
    }
    openAnalyticsApplicants(title, candidates);
}

function bindAnalyticsControls(container) {
    container.onwheel = event => {
        const svg = event.target.closest('.competition-network');
        if (!svg) return;
        event.preventDefault();
        const current = Number(svg.dataset.zoom) || 1;
        const factor = event.deltaY < 0 ? 1.12 : 1 / 1.12;
        setCompetitionZoom(
            svg,
            current * factor,
            event.clientX,
            event.clientY
        );
    };
    container.onclick = event => {
        const analyticsBar = event.target.closest('[data-analytics-drilldown]');
        if (analyticsBar) {
            openAnalyticsDrilldown(
                analyticsBar.dataset.analyticsDrilldown,
                analyticsBar.dataset.analyticsKey
            );
            return;
        }
        const toolbarToggle = event.target.closest('[data-analytics-toolbar-toggle]');
        if (toolbarToggle) {
            analyticsUi.toolbarCollapsed = !analyticsUi.toolbarCollapsed;
            const toolbar = toolbarToggle.closest('.analytics-toolbar');
            toolbar?.classList.toggle('is-collapsed', analyticsUi.toolbarCollapsed);
            toolbarToggle.setAttribute('aria-expanded', String(!analyticsUi.toolbarCollapsed));
            toolbarToggle.setAttribute('aria-label', analyticsUi.toolbarCollapsed
                ? 'Expand Analytics workspace controls'
                : 'Collapse Analytics workspace controls');
            toolbarToggle.title = analyticsUi.toolbarCollapsed ? 'Expand controls' : 'Collapse controls';
            return;
        }
        const zoomControl = event.target.closest(
            '[data-competition-zoom-in], [data-competition-zoom-out], [data-competition-zoom-reset]'
        );
        if (zoomControl) {
            const svg = zoomControl.closest('.competition-canvas')
                ?.querySelector('.competition-network');
            if (zoomControl.matches('[data-competition-zoom-reset]')) {
                resetCompetitionZoom(svg);
            } else {
                const current = Number(svg?.dataset.zoom) || 1;
                setCompetitionZoom(
                    svg,
                    current * (zoomControl.matches('[data-competition-zoom-in]') ? 1.2 : 1 / 1.2)
                );
            }
            return;
        }
        if (event.target.closest('[data-competition-focus-clear]')) {
            rerenderCompetitionFocus(container, '');
            return;
        }

        if (event.target.closest('[data-competition-focus-apply]')) {
            applyCompetitionFocusInput(container);
            return;
        }

        const competitionNode = event.target.closest(
            '[data-competition-university]'
        );
        if (competitionNode) {
            rerenderCompetitionFocus(
                container,
                competitionNode.dataset.competitionUniversity
            );
            return;
        }

        const exportOption = event.target.closest('[data-card-export]');
        if (exportOption) {
            const card = exportOption.closest('.analytics-card');
            if (card) exportAnalyticsCard(card, exportOption.dataset.cardExport);
            card?.querySelector('[data-card-export-menu]')?.setAttribute('hidden', '');
            card?.querySelector('[data-card-action="export"]')?.setAttribute('aria-expanded', 'false');
            return;
        }

        const action = event.target.closest('[data-card-action]');
        if (action) {
            const card = action.closest('.analytics-card');
            if (!card) return;
            if (action.dataset.cardAction === 'maximize') {
                const isMaximized = card.classList.toggle('is-maximized');
                analyticsUi.maximizedCard = isMaximized
                    ? card.dataset.cardTitle
                    : '';
                action.textContent = isMaximized ? 'Exit full view' : 'Full view';
                action.title = isMaximized ? 'Return this chart to the grid' : 'Open this chart in a full view';
                window.requestAnimationFrame(() => fitTreemapLabels(card));
            } else if (action.dataset.cardAction === 'export') {
                toggleAnalyticsExportMenu(card);
            } else if (action.dataset.cardAction === 'info') {
                const help = card.querySelector('.analytics-help');
                help.hidden = !help.hidden;
            }
            return;
        }

        if (event.target.closest('[data-priorities-all]')) {
            container.querySelectorAll('[data-priority-option]')
                .forEach(input => { input.checked = true; });
            updatePriorityPickerSummary(container);
            return;
        }
        if (event.target.closest('[data-priorities-none]')) {
            container.querySelectorAll('[data-priority-option]')
                .forEach(input => { input.checked = false; });
            updatePriorityPickerSummary(container);
            return;
        }
        if (event.target.closest('[data-close-priorities]')) {
            const picker = container.querySelector('.priority-picker');
            if (picker) picker.open = false;
            return;
        }
        if (event.target.closest('[data-apply-application-filters]')) {
            const scoreRange = container.querySelector('[data-score-range]');
            const minimumInput = scoreRange?.querySelector('[data-score-min]');
            const maximumInput = scoreRange?.querySelector('[data-score-max]');
            const absoluteMinimum = Number(scoreRange?.dataset.scoreMinimum);
            const absoluteMaximum = Number(scoreRange?.dataset.scoreMaximum);
            const minimum = Number(minimumInput?.value);
            const maximum = Number(maximumInput?.value);
            const isFullRange = Number.isFinite(absoluteMinimum)
                && Number.isFinite(absoluteMaximum)
                && minimum <= absoluteMinimum
                && maximum >= absoluteMaximum;
            analyticsUi.minimumCompetitionScore = isFullRange ? '' : String(minimum);
            analyticsUi.maximumCompetitionScore = isFullRange ? '' : String(maximum);
            analyticsUi.selectedPriorities = new Set(
                [...container.querySelectorAll('[data-priority-option]:checked')]
                    .map(input => Number(input.value))
            );
            const picker = container.querySelector('.priority-picker');
            if (picker) picker.open = false;
            renderAnalytics();
            return;
        }

        if (event.target.closest('[data-universities-all]')) {
            analyticsUi.selectedUniversities = new Set(analyticsFilterUniversities());
            container.querySelectorAll('[data-university-option]').forEach(input => {
                input.checked = true;
            });
            updateUniversityPickerSummary(container);
            return;
        }

        if (event.target.closest('[data-universities-none]')) {
            analyticsUi.selectedUniversities.clear();
            container.querySelectorAll('[data-university-option]').forEach(input => {
                input.checked = false;
            });
            updateUniversityPickerSummary(container);
            return;
        }

        if (event.target.closest('[data-apply-universities]')) {
            const picker = container.querySelector('.university-picker');
            if (picker) picker.open = false;
            renderAnalytics();
            return;
        }

        if (event.target.closest('[data-reset-filters]')) {
            resetAnalyticsFilters();
            renderAnalytics();
            return;
        }

        const jump = event.target.closest('[data-jump-section]');
        if (jump) {
            const id = jump.dataset.jumpSection;
            analyticsUi.collapsed.delete(id);
            renderAnalytics();
            window.setTimeout(() => {
                const section = container.querySelector(`[data-section="${id}"]`);
                if (section) {
                    container.scrollTo({
                        top: Math.max(0, section.offsetTop - 190),
                        behavior: 'auto'
                    });
                }
            }, 0);
            return;
        }

        const sectionToggle = event.target.closest('[data-section-toggle]');
        if (sectionToggle) {
            const section = sectionToggle.closest('.analytics-section');
            const id = section.dataset.section;
            if (analyticsUi.collapsed.has(id)) analyticsUi.collapsed.delete(id);
            else analyticsUi.collapsed.add(id);
            section.classList.toggle('collapsed');
            sectionToggle.setAttribute('aria-expanded', String(!section.classList.contains('collapsed')));
            return;
        }

        if (event.target.closest('[data-expand-all]')) {
            analyticsUi.collapsed.clear();
            renderAnalytics();
            return;
        }

        if (event.target.closest('[data-reset-analytics]')) {
            analyticsUi.zoom = 100;
            analyticsUi.density = 'comfortable';
            analyticsUi.fullLabels = false;
            analyticsUi.competitionFocus = '';
            analyticsUi.networkResolution = 1;
            analyticsUi.networkSeed = 42;
            analyticsUi.networkRandomness = 0.01;
            analyticsUi.networkEdgeLimit = '1000';
            analyticsUi.networkLabelLimit = 45;
            analyticsUi.networkSizeMetric = 'strength';
            analyticsUi.networkLayout = 'force';
            analyticsUi.networkPalette = 'ocean';
            analyticsUi.networkCustomColor = '#55b5fa';
            analyticsUi.networkLegendCollapsed = false;
            analyticsUi.maximizedCard = '';
            analyticsUi.collapsed = new Set(['relationships', 'comparison', 'growth']);
            analyticsUi.toolbarCollapsed = false;
            renderAnalytics();
        }
    };

    container.onkeydown = event => {
        const competitionNode = event.target.closest(
            '[data-competition-university]'
        );
        if (competitionNode
                && (event.key === 'Enter' || event.key === ' ')) {
            event.preventDefault();
            rerenderCompetitionFocus(
                container,
                competitionNode.dataset.competitionUniversity
            );
            return;
        }
        if (event.target.matches('[data-competition-focus-input]')
                && event.key === 'Enter') {
            event.preventDefault();
            applyCompetitionFocusInput(container);
        }
    };

    container.onchange = event => {
        const target = event.target;
        if (target.matches('[data-analytics-zoom]')) {
            analyticsUi.zoom = Number(target.value) || 100;
            applyAnalyticsSettings(container.querySelector('.analytics-workspace'));
        } else if (target.matches('[data-analytics-density]')) {
            analyticsUi.density = target.value;
            applyAnalyticsSettings(container.querySelector('.analytics-workspace'));
        } else if (target.matches('[data-analytics-labels]')) {
            analyticsUi.fullLabels = target.checked;
            refreshAnalyticsLabels(container);
        } else if (target.matches('[data-date-start]')) {
            analyticsUi.startDate = target.value;
            if (analyticsUi.endDate && analyticsUi.startDate > analyticsUi.endDate) {
                analyticsUi.endDate = analyticsUi.startDate;
            }
            renderAnalytics();
        } else if (target.matches('[data-date-end]')) {
            analyticsUi.endDate = target.value;
            if (analyticsUi.startDate && analyticsUi.endDate < analyticsUi.startDate) {
                analyticsUi.startDate = analyticsUi.endDate;
            }
            renderAnalytics();
        } else if (target.matches('[data-priority-option]')) {
            updatePriorityPickerSummary(container);
        } else if (target.matches('[data-university-option]')) {
            if (target.checked) analyticsUi.selectedUniversities.add(target.value);
            else analyticsUi.selectedUniversities.delete(target.value);
            updateUniversityPickerSummary(container);
        }
    };

    container.oninput = event => {
        const target = event.target;
        if (target.matches('[data-score-min], [data-score-max]')) {
            updateScoreRangePreview(container, target);
            return;
        }
        if (target.matches('[data-competition-focus-input]')) {
            target.setCustomValidity('');
            return;
        }
        if (!target.matches('[data-university-search]')) return;
        const query = target.value.trim().toLocaleLowerCase();
        container.querySelectorAll('.university-option').forEach(option => {
            option.hidden = query && !option.dataset.search.includes(query);
        });
    };
}function analyticsFilterData() {
    return analytics.filterData || {};
}

function analyticsCapabilities() {
    return analyticsFilterData().capabilities || {};
}

function analyticsFilterDates() {
    const dates = analyticsFilterData().dates;
    return Array.isArray(dates) ? dates : [];
}

function analyticsFilterUniversities() {
    const universities = analyticsFilterData().universities;
    return Array.isArray(universities) ? universities : [];
}

function analyticsFilterPriorities() {
    const priorities = analyticsFilterData().applicationFacts?.priorities;
    return Array.isArray(priorities)
        ? priorities.map(Number).filter(priority => priority > 0)
        : [];
}

function initializeAnalyticsFilters() {
    if (analyticsUi.filtersInitialized) return;
    const dates = analyticsFilterDates();
    const universities = analyticsFilterUniversities();
    analyticsUi.startDate = dates[0] || '';
    analyticsUi.endDate = dates[dates.length - 1] || '';
    analyticsUi.selectedUniversities = new Set(universities);
    analyticsUi.selectedPriorities = new Set(analyticsFilterPriorities());
    analyticsUi.filtersInitialized = true;
}

function resetAnalyticsFilters() {
    const dates = analyticsFilterDates();
    analyticsUi.startDate = dates[0] || '';
    analyticsUi.endDate = dates[dates.length - 1] || '';
    analyticsUi.selectedUniversities = new Set(
        analyticsFilterUniversities()
    );
    analyticsUi.minimumCompetitionScore = '';
    analyticsUi.maximumCompetitionScore = '';
    analyticsUi.selectedPriorities = new Set(analyticsFilterPriorities());
}

function analyticsFactSelected(row, universityKey) {
    const date = String(row.date || '');
    const university = String(row[universityKey] || '');
    return date >= analyticsUi.startDate
        && date <= analyticsUi.endDate
        && analyticsUi.selectedUniversities.has(university);
}

function filteredAnalyticsRows(rows, universityKey) {
    return (Array.isArray(rows) ? rows : []).filter(row =>
        analyticsFactSelected(row, universityKey)
    );
}

function aggregateAnalyticsEntities(rows, universityKey) {
    const totals = new Map();
    for (const row of filteredAnalyticsRows(rows, universityKey)) {
        const label = String(row.label || '');
        const total = totals.get(label) || {
            label,
            applications: 0,
            people: 0,
            firstPriorities: 0,
            budget: 0,
            contract: 0,
            scoreSum: 0,
            scoreCount: 0
        };
        for (const key of [
            'applications', 'people', 'firstPriorities',
            'budget', 'contract', 'scoreSum', 'scoreCount'
        ]) {
            total[key] += Number(row[key]) || 0;
        }
        totals.set(label, total);
    }
    return [...totals.values()].sort((left, right) =>
        right.applications - left.applications
        || left.label.localeCompare(right.label)
    );
}

function analyticsRanks(entries) {
    const ordered = [...entries]
        .filter(row => Number(row.applications) > 0)
        .sort((left, right) =>
            right.applications - left.applications
            || left.label.localeCompare(right.label)
        );
    const ranks = new Map();
    let previousApplications = null;
    let rank = 0;
    ordered.forEach((row, index) => {
        const applications = Number(row.applications);
        if (applications !== previousApplications) {
            rank = index + 1;
            previousApplications = applications;
        }
        ranks.set(row.label, rank);
    });
    return ranks;
}

function buildFilteredTrend(rows, universityKey, entityLimit = 20) {
    const selectedRows = filteredAnalyticsRows(rows, universityKey);
    const dates = analyticsFilterDates().filter(date =>
        date >= analyticsUi.startDate
        && date <= analyticsUi.endDate
    );
    if (dates.length < 2 || !selectedRows.length) {
        return {
            available: false,
            entities: [],
            rapidGrowth: [],
            stalled: []
        };
    }

    const byLabel = new Map();
    for (const row of selectedRows) {
        const label = String(row.label || '');
        const entity = byLabel.get(label) || {
            label,
            applications: 0,
            peopleGrowth: 0,
            applicationGrowth: 0,
            firstPriorityGrowth: 0,
            byDate: new Map()
        };
        const day = entity.byDate.get(row.date) || {
            applications: 0,
            people: 0,
            firstPriorities: 0
        };
        day.applications += Number(row.applications) || 0;
        day.people += Number(row.people) || 0;
        day.firstPriorities += Number(row.firstPriorities) || 0;
        entity.byDate.set(row.date, day);
        entity.applications += Number(row.applications) || 0;
        entity.applicationGrowth += Number(row.applications) || 0;
        entity.peopleGrowth += Number(row.people) || 0;
        entity.firstPriorityGrowth += Number(row.firstPriorities) || 0;
        byLabel.set(label, entity);
    }

    const firstDate = dates[0];
    const latestDate = dates[dates.length - 1];
    const previousDate = dates[dates.length - 2];
    const totals = [...byLabel.values()];
    const endRanks = analyticsRanks(totals.map(entity => ({
        label: entity.label,
        applications: entity.byDate.get(latestDate)?.applications || 0
    })));
    const startRanks = analyticsRanks(totals.map(entity => ({
        label: entity.label,
        applications: entity.byDate.get(firstDate)?.applications || 0
    })));

    const entities = totals.map(entity => {
        const latestApplications = entity.byDate.get(latestDate)?.applications || 0;
        const previousApplications = entity.byDate.get(previousDate)?.applications || 0;
        const firstApplications = entity.byDate.get(firstDate)?.applications || 0;
        const rank = endRanks.get(entity.label) ?? null;
        const firstRank = startRanks.get(entity.label) ?? null;
        const rankStatus = latestApplications <= 0
            ? 'inactive'
            : firstApplications <= 0
                ? 'new'
                : 'ranked';
        return {
            label: entity.label,
            applications: entity.applications,
            peopleGrowth: entity.peopleGrowth,
            applicationGrowth: entity.applicationGrowth,
            firstPriorityGrowth: entity.firstPriorityGrowth,
            rank,
            rankStatus,
            rankChange: rankStatus === 'ranked'
                ? firstRank - rank
                : null,
            acceleration: latestApplications - previousApplications,
            latestApplications,
            previousApplications,
            rapidGrowth: latestApplications >= 5
                && latestApplications >= Math.max(1, previousApplications) * 2,
            stalled: previousApplications > 0 && latestApplications === 0
        };
    }).sort((left, right) =>
        (left.rank ?? Number.MAX_SAFE_INTEGER)
            - (right.rank ?? Number.MAX_SAFE_INTEGER)
        || left.label.localeCompare(right.label)
    );

    return {
        available: true,
        firstDate,
        latestDate,
        previousDate,
        entities: entityLimit == null ? entities : entities.slice(0, entityLimit),
        rapidGrowth: entities.filter(row => row.rapidGrowth)
            .sort((left, right) => right.latestApplications - left.latestApplications)
            .slice(0, 12),
        stalled: entities.filter(row => row.stalled)
            .sort((left, right) => right.applications - left.applications)
            .slice(0, 12)
    };
}

function buildUniversityCompetition(data) {
    const selectedDates = analyticsFilterDates().filter(date =>
        date >= analyticsUi.startDate
            && date <= analyticsUi.endDate
    );
    const firstAvailableDate = analyticsFilterDates()[0] || '';
    const lastAvailableDate = analyticsFilterDates().at(-1) || '';
    const completeRange = selectedDates.length
        && selectedDates[0] === firstAvailableDate
        && selectedDates.at(-1) === lastAvailableDate;
    const rangeData = completeRange || !selectedDates.length
        ? null
        : (Array.isArray(data.universityCompetitionRanges)
            ? data.universityCompetitionRanges
            : []).find(range =>
                range.startDate === selectedDates[0]
                    && range.endDate === selectedDates.at(-1)
            ) || null;
    const rangeUniversities = Array.isArray(rangeData?.universities)
        ? rangeData.universities
        : [];
    const rangeSpecialities = Array.isArray(rangeData?.specialities)
        ? rangeData.specialities
        : [];
    const allDates = analyticsFilterDates();
    const pairRows = rangeData
        ? (Array.isArray(rangeData.daily) ? rangeData.daily : []).map(row => [
            allDates[Number(row[0])],
            rangeUniversities[Number(row[1])],
            rangeUniversities[Number(row[2])],
            row[3],
            row[4],
            row[5]
        ])
        : data.universityCompetitionDaily;
    const directionRows = rangeData
        ? (Array.isArray(rangeData.directions)
            ? rangeData.directions
            : []).map(row => [
                rangeData.startDate,
                rangeUniversities[Number(row[0])],
                rangeUniversities[Number(row[1])],
                rangeSpecialities[Number(row[2])],
                row[3]
            ])
        : data.universityCompetitionDirectionDaily;
    const peopleByUniversity = rangeData
        ? new Map((Array.isArray(rangeData.universityPeople)
            ? rangeData.universityPeople
            : []).map(row => [
                String(rangeUniversities[Number(row[0])] || ''),
                Number(row[1]) || 0
            ]))
        : null;
    const pairTotals = new Map();
    const availableUniversities = new Set();
    for (const row of Array.isArray(pairRows) ? pairRows : []) {
        const tuple = Array.isArray(row);
        const date = String(tuple ? row[0] : row.date || '');
        const source = String(tuple ? row[1] : row.source || '');
        const target = String(tuple ? row[2] : row.target || '');
        if (date < analyticsUi.startDate
                || date > analyticsUi.endDate) continue;
        const selectedPair = analyticsUi.selectedUniversities.has(source)
            && analyticsUi.selectedUniversities.has(target);
        if (!selectedPair) continue;
        availableUniversities.add(source);
        availableUniversities.add(target);
        const key = `${source}${target}`;
        const edge = pairTotals.get(key) || {
            source,
            target,
            people: 0,
            sourceFirstPriorities: 0,
            targetFirstPriorities: 0,
            daily: new Map(),
            directions: []
        };
        const people = Number(tuple ? row[3] : row.people) || 0;
        edge.people += people;
        edge.sourceFirstPriorities += Number(
            tuple ? row[4] : row.sourceFirstPriorities
        ) || 0;
        edge.targetFirstPriorities += Number(
            tuple ? row[5] : row.targetFirstPriorities
        ) || 0;
        edge.daily.set(date, (edge.daily.get(date) || 0) + people);
        pairTotals.set(key, edge);
    }

    const directionTotals = new Map();
    for (const row of Array.isArray(directionRows)
            ? directionRows : []) {
        const tuple = Array.isArray(row);
        const date = String(tuple ? row[0] : row.date || '');
        const source = String(tuple ? row[1] : row.source || '');
        const target = String(tuple ? row[2] : row.target || '');
        if (date < analyticsUi.startDate
                || date > analyticsUi.endDate) continue;
        const pairKey = `${source}${target}`;
        if (!pairTotals.has(pairKey)) continue;
        const speciality = String(tuple ? row[3] : row.speciality || '');
        const people = Number(tuple ? row[4] : row.people) || 0;
        const directions = directionTotals.get(pairKey)
            || new Map();
        directions.set(
            speciality,
            (directions.get(speciality) || 0) + people
        );
        directionTotals.set(pairKey, directions);
    }

    const edges = [...pairTotals.entries()].map(([key, edge]) => {
        const directions = [...(directionTotals.get(key)
                || new Map()).entries()]
            .map(([speciality, people]) => ({speciality, people}))
            .sort((left, right) => right.people - left.people
                || left.speciality.localeCompare(right.speciality));
        return {
            ...edge,
            daily: [...edge.daily.entries()]
                .sort(([left], [right]) => left.localeCompare(right))
                .map(([date, people]) => ({date, people})),
            directions
        };
    }).sort((left, right) => right.people - left.people
        || left.source.localeCompare(right.source)
        || left.target.localeCompare(right.target));

    return {
        edges,
        peopleByUniversity,
        rangeRecalculated: Boolean(rangeData),
        availableUniversities: [...availableUniversities]
            .filter(Boolean)
            .sort((left, right) => left.localeCompare(right))
    };
}
function buildFilteredAnalyticsFromFacts(data) {
    const facts = data.applicationFacts || {};
    const rows = Array.isArray(facts.rows) ? facts.rows : [];
    const dates = analyticsFilterDates();
    const universitiesDimension = analyticsFilterUniversities();
    const specialitiesDimension = Array.isArray(facts.specialities)
        ? facts.specialities : [];
    const programsDimension = Array.isArray(facts.programs)
        ? facts.programs : [];
    const availablePriorities = analyticsFilterPriorities();
    const priorityFilterActive = analyticsUi.selectedPriorities.size
        !== availablePriorities.length;
    const minimumScore = analyticsUi.minimumCompetitionScore === ''
        ? null : Number(analyticsUi.minimumCompetitionScore);
    const maximumScore = analyticsUi.maximumCompetitionScore === ''
        ? null : Number(analyticsUi.maximumCompetitionScore);
    const scoreFilterActive = Number.isFinite(minimumScore)
        || Number.isFinite(maximumScore);
    const selectedFacts = [];
    for (const tuple of rows) {
        const date = dates[Number(tuple[0])];
        const university = universitiesDimension[Number(tuple[1])];
        if (!date || !university
                || date < analyticsUi.startDate
                || date > analyticsUi.endDate
                || !analyticsUi.selectedUniversities.has(university)) continue;
        const priority = Number(tuple[5]) || 0;
        if (priorityFilterActive
                && !analyticsUi.selectedPriorities.has(priority)) continue;
        const rawScore = tuple[6];
        const score = rawScore == null ? null : Number(rawScore);
        if (scoreFilterActive && !Number.isFinite(score)) continue;
        if (Number.isFinite(minimumScore) && score < minimumScore) continue;
        if (Number.isFinite(maximumScore) && score > maximumScore) continue;
        selectedFacts.push(tuple);
    }

    const createEntity = (label, university) => ({
        label,
        university,
        applications: 0,
        firstPriorities: 0,
        budget: 0,
        contract: 0,
        scoreSum: 0,
        scoreCount: 0,
        identities: new Set(),
        firstDateByIdentity: new Map(),
        daily: new Map()
    });
    const addEntity = (
            entities, key, label, university, tuple
    ) => {
        const entity = entities.get(key)
            || createEntity(label, university);
        const dateIndex = Number(tuple[0]);
        const identity = Number(tuple[4]);
        const priority = Number(tuple[5]) || 0;
        const rawScore = tuple[6];
        const score = rawScore == null ? null : Number(rawScore);
        const budget = Number(tuple[7]);
        const day = entity.daily.get(dateIndex) || {
            applications: 0,
            firstPriorities: 0,
            budget: 0,
            contract: 0,
            scoreSum: 0,
            scoreCount: 0,
            people: 0
        };
        entity.applications++;
        day.applications++;
        if (priority === 1) {
            entity.firstPriorities++;
            day.firstPriorities++;
        }
        if (budget === 1) {
            entity.budget++;
            day.budget++;
        } else if (budget === 0) {
            entity.contract++;
            day.contract++;
        }
        if (Number.isFinite(score)) {
            entity.scoreSum += score;
            entity.scoreCount++;
            day.scoreSum += score;
            day.scoreCount++;
        }
        if (identity >= 0) {
            entity.identities.add(identity);
            const firstDate = entity.firstDateByIdentity.get(identity);
            if (firstDate == null || dateIndex < firstDate) {
                entity.firstDateByIdentity.set(identity, dateIndex);
            }
        }
        entity.daily.set(dateIndex, day);
        entities.set(key, entity);
        return entity;
    };
    const entityDailyRows = entities => {
        const result = [];
        for (const entity of entities.values()) {
            for (const firstDate of entity.firstDateByIdentity.values()) {
                const day = entity.daily.get(firstDate);
                if (day) day.people++;
            }
            for (const [dateIndex, day] of entity.daily) {
                result.push({
                    date: dates[dateIndex],
                    university: entity.university,
                    label: entity.label,
                    ...day
                });
            }
        }
        return result;
    };

    const universityEntities = new Map();
    const specialityEntities = new Map();
    const programEntities = new Map();
    const programsByUniversity = new Map();
    const networkTotals = new Map();
    const scoreTotals = new Map();
    const nmtAveragesByIdentity = new Map();
    const nmtPerfectCountByIdentity = new Map();
    const nmtReportPersonIdByIdentity = new Map();
    const universityApplicants = new Map();
    const specialityApplicants = new Map();
    const competitionScoreApplicants = new Map();
    const priorityApplicants = new Map();
    const priorityTotals = new Map();
    const offers = new Set();
    const addApplicant = (groups, key, identity, reportPersonId) => {
        if (identity < 0 || reportPersonId <= 0 || !key) return;
        const candidates = groups.get(key) || new Map();
        const candidate = candidates.get(identity) || {
            id: reportPersonId,
            applications: 0
        };
        candidate.applications++;
        candidates.set(identity, candidate);
        groups.set(key, candidates);
    };
    const membershipsByIdentity = new Map();
    for (const tuple of selectedFacts) {
        const dateIndex = Number(tuple[0]);
        const universityIndex = Number(tuple[1]);
        const specialityIndex = Number(tuple[2]);
        const programIndex = Number(tuple[3]);
        const identity = Number(tuple[4]);
        const priority = Number(tuple[5]) || 0;
        const rawScore = tuple[6];
        const score = rawScore == null ? null : Number(rawScore);
        const university = universitiesDimension[universityIndex] || '';
        const speciality = specialitiesDimension[specialityIndex] || '';
        const program = programsDimension[programIndex] || '';
        const reportPersonId = Number(tuple[11]);
        addEntity(universityEntities, universityIndex, university, university, tuple);
        addEntity(specialityEntities, `${universityIndex}:${specialityIndex}`,
            speciality, university, tuple);
        addEntity(programEntities, `${universityIndex}:${programIndex}`,
            `${university} - ${program}`, university, tuple);
        const programs = programsByUniversity.get(universityIndex) || new Set();
        programs.add(programIndex);
        programsByUniversity.set(universityIndex, programs);
        const networkKey = `${universityIndex}:${programIndex}`;
        const network = networkTotals.get(networkKey) || {
            source: university,
            target: program,
            applications: 0
        };
        network.applications++;
        networkTotals.set(networkKey, network);
        if (Number.isFinite(score)) {
            const lower = Math.floor(score / 10) * 10;
            scoreTotals.set(lower, (scoreTotals.get(lower) || 0) + 1);
        }
        if (identity >= 0 && reportPersonId > 0) {
            addApplicant(universityApplicants, university, identity, reportPersonId);
            addApplicant(specialityApplicants, speciality, identity, reportPersonId);
            if (Number.isFinite(score)) {
                const lower = Math.floor(score / 10) * 10;
                addApplicant(competitionScoreApplicants,
                    `${lower}-${lower + 9}`, identity, reportPersonId);
            }
            if (priority > 0) {
                addApplicant(priorityApplicants, String(priority),
                    identity, reportPersonId);
            }
        }
        const rawAverageNmtScore = tuple[9];
        const averageNmtScore = rawAverageNmtScore == null
            ? null : Number(rawAverageNmtScore);
        if (identity >= 0 && reportPersonId > 0
            && Number.isFinite(averageNmtScore)) {
            const identityAverages = nmtAveragesByIdentity.get(identity)
                || new Set();
            identityAverages.add(averageNmtScore);
            nmtAveragesByIdentity.set(identity, identityAverages);
        }
        if (identity >= 0 && reportPersonId > 0) {
            const perfectCount = Number(tuple[10]) || 0;
            nmtPerfectCountByIdentity.set(identity, Math.max(
                nmtPerfectCountByIdentity.get(identity) || 0,
                perfectCount
            ));
            nmtReportPersonIdByIdentity.set(identity, reportPersonId);
        }

        if (priority > 0) {
            priorityTotals.set(priority,
                (priorityTotals.get(priority) || 0) + 1);
        }
        offers.add(Number(tuple[8]));
        if (identity < 0) continue;
        const memberships = membershipsByIdentity.get(identity) || new Map();
        const membership = memberships.get(universityIndex) || {
            universityIndex,
            firstDate: dateIndex,
            hasFirstPriority: false,
            specialities: new Set()
        };
        membership.firstDate = Math.min(membership.firstDate, dateIndex);
        membership.hasFirstPriority ||= priority === 1;
        membership.specialities.add(specialityIndex);
        memberships.set(universityIndex, membership);
        membershipsByIdentity.set(identity, memberships);
    }

    const universityDaily = entityDailyRows(universityEntities);
    const specialityDaily = entityDailyRows(specialityEntities);
    const programDaily = entityDailyRows(programEntities);
    const activeUniversityTotals = new Map(
        [...universityEntities.entries()].map(([index, entity]) => [index, {
            label: entity.label,
            applications: entity.applications,
            people: entity.identities.size,
            firstPriorities: entity.firstPriorities,
            budget: entity.budget,
            contract: entity.contract,
            scoreSum: entity.scoreSum,
            scoreCount: entity.scoreCount
        }])
    );
    const universities = universitiesDimension
        .map((name, index) => ({name, index}))
        .filter(row => analyticsUi.selectedUniversities.has(row.name))
        .map(row => activeUniversityTotals.get(row.index) || {
            label: row.name,
            applications: 0,
            people: 0,
            firstPriorities: 0,
            budget: 0,
            contract: 0,
            scoreSum: 0,
            scoreCount: 0
        })
        .sort((left, right) => right.applications - left.applications
            || left.label.localeCompare(right.label));
    const specialities = aggregateAnalyticsEntities(
        specialityDaily, 'university'
    );

    const peopleByUniversityIndex = new Map();
    const pairTotals = new Map();
    for (const memberships of membershipsByIdentity.values()) {
        const members = [...memberships.values()].sort((left, right) =>
            universitiesDimension[left.universityIndex].localeCompare(
                universitiesDimension[right.universityIndex]
            ));
        for (const member of members) {
            peopleByUniversityIndex.set(member.universityIndex,
                (peopleByUniversityIndex.get(member.universityIndex) || 0) + 1);
        }
        for (let leftIndex = 0; leftIndex < members.length; leftIndex++) {
            for (let rightIndex = leftIndex + 1; rightIndex < members.length; rightIndex++) {
                const left = members[leftIndex];
                const right = members[rightIndex];
                const key = `${left.universityIndex}:${right.universityIndex}`;
                const edge = pairTotals.get(key) || {
                    source: universitiesDimension[left.universityIndex],
                    target: universitiesDimension[right.universityIndex],
                    people: 0,
                    sourceFirstPriorities: 0,
                    targetFirstPriorities: 0,
                    daily: new Map(),
                    directions: new Map()
                };
                edge.people++;
                edge.sourceFirstPriorities += left.hasFirstPriority ? 1 : 0;
                edge.targetFirstPriorities += right.hasFirstPriority ? 1 : 0;
                const overlapDate = dates[Math.max(left.firstDate, right.firstDate)];
                edge.daily.set(overlapDate, (edge.daily.get(overlapDate) || 0) + 1);
                for (const specialityIndex of left.specialities) {
                    if (right.specialities.has(specialityIndex)) {
                        edge.directions.set(specialityIndex,
                            (edge.directions.get(specialityIndex) || 0) + 1);
                    }
                }
                pairTotals.set(key, edge);
            }
        }
    }
    const edges = [...pairTotals.values()].map(edge => ({
        ...edge,
        daily: [...edge.daily.entries()]
            .sort(([left], [right]) => left.localeCompare(right))
            .map(([date, people]) => ({date, people})),
        directions: [...edge.directions.entries()]
            .map(([index, people]) => ({
                speciality: specialitiesDimension[index] || '', people
            }))
            .sort((left, right) => right.people - left.people
                || left.speciality.localeCompare(right.speciality))
    })).sort((left, right) => right.people - left.people
        || left.source.localeCompare(right.source)
        || left.target.localeCompare(right.target));
    const peopleByUniversity = new Map(
        [...peopleByUniversityIndex.entries()].map(([index, people]) => [
            universitiesDimension[index], people
        ])
    );
    const universityCompetition = {
        edges,
        peopleByUniversity,
        rangeRecalculated: true,
        availableUniversities: [...new Set(edges.flatMap(edge => [
            edge.source, edge.target
        ]))].sort((left, right) => left.localeCompare(right))
    };
    universityCompetition.nodes = universities.map(row => ({
        name: row.label,
        people: peopleByUniversity.get(row.label) || 0,
        applications: row.applications,
        firstPriorities: row.firstPriorities,
        programs: programsByUniversity.get(
            universitiesDimension.indexOf(row.label)
        )?.size || 0
    }));

    const heatmap = {
        rows: universities.map(row => row.label),
        columns: specialities.map(row => row.label),
        cells: [...specialityEntities.values()].map(entity => ({
            row: entity.university,
            column: entity.label,
            applications: entity.applications
        }))
    };
    const nmtAverageTotals = new Map();
    const nmtAverageApplicants = new Map();
    for (const [identity, averages] of nmtAveragesByIdentity.entries()) {
        const values = [...averages];
        const average = values.reduce((sum, value) => sum + value, 0)
            / values.length;
        if (average < 100) continue;
        const lower = Math.floor(average / 10) * 10;
        const label = `${lower}-${lower + 9}`;
        nmtAverageTotals.set(lower,
            (nmtAverageTotals.get(lower) || 0) + 1);
        addApplicant(nmtAverageApplicants, label, identity,
            nmtReportPersonIdByIdentity.get(identity) || -1);
    }
    const perfectCounts = [...nmtPerfectCountByIdentity.values()];
    const nmtPerfectApplicants = new Map();
    const nmtPerfectScoreDistribution = [1, 2, 3, 4].map(threshold => {
        const applicants = [...nmtPerfectCountByIdentity.entries()]
            .filter(([, count]) => count >= threshold)
            .map(([identity, perfectScores]) => ({
                id: nmtReportPersonIdByIdentity.get(identity) || -1,
                perfectScores
            }))
            .filter(applicant => applicant.id > 0);
        nmtPerfectApplicants.set(threshold, applicants);
        return {
            label: `At least ${threshold} ${threshold === 1 ? 'subject' : 'subjects'}`,
            people: perfectCounts.filter(count => count >= threshold).length
        };
    });
    const applicantLists = groups => new Map(
        [...groups.entries()].map(([key, candidates]) => [
            key, [...candidates.values()]
        ])
    );
    const overviewTotals = [...universityEntities.values()].reduce((total, entity) => {
        total.applications += entity.applications;
        total.firstPriorities += entity.firstPriorities;
        total.budget += entity.budget;
        total.contract += entity.contract;
        total.scoreSum += entity.scoreSum;
        total.scoreCount += entity.scoreCount;
        return total;
    }, {applications: 0, firstPriorities: 0, budget: 0, contract: 0,
        scoreSum: 0, scoreCount: 0});
    return {
        overview: {
            universities: analyticsUi.selectedUniversities.size,
            activeUniversities: universityEntities.size,
            catalogOffers: offers.size,
            ...overviewTotals,
            averageScore: overviewTotals.scoreCount
                ? overviewTotals.scoreSum / overviewTotals.scoreCount : null
        },
        universities,
        specialities,
        scoreDistribution: [...scoreTotals.entries()]
            .sort(([left], [right]) => left - right)
            .map(([lower, applications]) => ({label: `${lower}-${lower + 9}`, applications})),
        nmtAverageDistribution: [...nmtAverageTotals.entries()]
            .sort(([left], [right]) => left - right)
            .map(([lower, people]) => ({label: `${lower}-${lower + 9}`, people})),
        nmtPerfectScoreDistribution,
        universityApplicants: applicantLists(universityApplicants),
        specialityApplicants: applicantLists(specialityApplicants),
        competitionScoreApplicants: applicantLists(competitionScoreApplicants),
        nmtAverageApplicants: applicantLists(nmtAverageApplicants),
        nmtPerfectApplicants,
        priorityApplicants: applicantLists(priorityApplicants),
        priorityDistribution: [...priorityTotals.entries()]
            .sort(([left], [right]) => left - right)
            .map(([priority, applications]) => ({priority, applications})),
        heatmap,
        network: [...networkTotals.values()].sort((left, right) =>
            right.applications - left.applications
            || left.source.localeCompare(right.source)
            || left.target.localeCompare(right.target)).slice(0, 80),
        universityCompetition,
        trends: {
            universities: buildFilteredTrend(universityDaily, 'label', null),
            specialities: buildFilteredTrend(specialityDaily, 'university', null),
            programs: buildFilteredTrend(programDaily, 'university', null)
        }
    };
}

function buildFilteredAnalytics() {
    initializeAnalyticsFilters();
    const data = analyticsFilterData();
    if (Array.isArray(data.applicationFacts?.rows)) {
        return buildFilteredAnalyticsFromFacts(data);
    }
    const universityRows = filteredAnalyticsRows(
        data.universityDaily,
        'label'
    );
    const specialityRows = filteredAnalyticsRows(
        data.specialityDaily,
        'university'
    );
    const programRows = filteredAnalyticsRows(
        data.programDaily,
        'university'
    );
    const activeUniversities = aggregateAnalyticsEntities(
        data.universityDaily,
        'label'
    );
    const activeUniversityByName = new Map(activeUniversities.map(row => [row.label, row]));
    const universities = analyticsFilterUniversities()
        .filter(name => analyticsUi.selectedUniversities.has(name))
        .map(name => activeUniversityByName.get(name) || {
            label: name,
            applications: 0,
            people: 0,
            firstPriorities: 0,
            budget: 0,
            contract: 0,
            scoreSum: 0,
            scoreCount: 0
        })
        .sort((left, right) => right.applications - left.applications
            || left.label.localeCompare(right.label));
    const specialities = aggregateAnalyticsEntities(
        data.specialityDaily,
        'university'
    );
    const universityCompetition = buildUniversityCompetition(data);
    const universityMetrics = new Map(universities.map(row => [
        row.label,
        {
            people: universityCompetition.peopleByUniversity
                    ?.get(row.label)
                ?? (Number(row.people) || 0),
            applications: Number(row.applications) || 0,
            firstPriorities: Number(row.firstPriorities) || 0,
            programs: 0
        }
    ]));
    const programsByUniversity = new Map();
    for (const row of programRows) {
        const programs = programsByUniversity.get(row.university)
            || new Set();
        programs.add(row.label);
        programsByUniversity.set(row.university, programs);
    }
    for (const [university, programs] of programsByUniversity) {
        const metrics = universityMetrics.get(university) || {
            people: 0,
            applications: 0,
            firstPriorities: 0,
            programs: 0
        };
        metrics.programs = programs.size;
        universityMetrics.set(university, metrics);
    }
    universityCompetition.nodes = [...universityMetrics.entries()]
        .map(([name, metrics]) => ({name, ...metrics}));

    const scoreTotals = new Map();
    for (const row of filteredAnalyticsRows(data.scoreDaily, 'university')) {
        const lower = Number(row.lower) || 0;
        scoreTotals.set(
            lower,
            (scoreTotals.get(lower) || 0)
                + (Number(row.applications) || 0)
        );
    }
    const scores = [...scoreTotals.entries()]
        .sort(([left], [right]) => left - right)
        .map(([lower, applications]) => ({
            label: `${lower}–${lower + 9}`,
            applications
        }));

    const priorityTotals = new Map();
    for (const row of filteredAnalyticsRows(data.priorityDaily, 'university')) {
        const priority = Number(row.priority) || 0;
        priorityTotals.set(
            priority,
            (priorityTotals.get(priority) || 0)
                + (Number(row.applications) || 0)
        );
    }
    const priorities = [...priorityTotals.entries()]
        .sort(([left], [right]) => left - right)
        .map(([priority, applications]) => ({priority, applications}));

    const heatRows = universities.map(row => row.label);
    const heatColumns = specialities.map(row => row.label);
    const heatRowSet = new Set(heatRows);
    const heatColumnSet = new Set(heatColumns);
    const heatCells = new Map();
    for (const row of specialityRows) {
        if (!heatRowSet.has(row.university)
                || !heatColumnSet.has(row.label)) continue;
        const key = `${row.university}${row.label}`;
        heatCells.set(
            key,
            (heatCells.get(key) || 0)
                + (Number(row.applications) || 0)
        );
    }
    const heatmap = {
        rows: heatRows,
        columns: heatColumns,
        cells: [...heatCells.entries()].map(([key, applications]) => {
            const [row, column] = key.split('');
            return {row, column, applications};
        })
    };

    const networkTotals = new Map();
    for (const row of programRows) {
        const key = `${row.university}${row.label}`;
        const edge = networkTotals.get(key) || {
            source: row.university,
            target: row.label,
            applications: 0
        };
        edge.applications += Number(row.applications) || 0;
        networkTotals.set(key, edge);
    }
    const network = [...networkTotals.values()]
        .sort((left, right) =>
            right.applications - left.applications
            || left.source.localeCompare(right.source)
            || left.target.localeCompare(right.target)
        )
        .slice(0, 80);

    const overview = universityRows.reduce((total, row) => {
        total.applications += Number(row.applications) || 0;
        total.firstPriorities += Number(row.firstPriorities) || 0;
        total.budget += Number(row.budget) || 0;
        total.contract += Number(row.contract) || 0;
        total.scoreSum += Number(row.scoreSum) || 0;
        total.scoreCount += Number(row.scoreCount) || 0;
        total.labels.add(row.label);
        return total;
    }, {
        applications: 0,
        firstPriorities: 0,
        budget: 0,
        contract: 0,
        scoreSum: 0,
        scoreCount: 0,
        labels: new Set()
    });

    const catalogOffers = (Array.isArray(data.offerCatalog) ? data.offerCatalog : [])
        .filter(row => analyticsUi.selectedUniversities.has(row.university))
        .reduce((sum, row) => sum + (Number(row.offers) || 0), 0);

    return {
        overview: {
            universities: analyticsUi.selectedUniversities.size,
            activeUniversities: overview.labels.size,
            catalogOffers,
            applications: overview.applications,
            firstPriorities: overview.firstPriorities,
            budget: overview.budget,
            contract: overview.contract,
            averageScore: overview.scoreCount
                ? overview.scoreSum / overview.scoreCount
                : null
        },
        universities,
        specialities,
        scoreDistribution: scores,
        nmtAverageDistribution: data.nmtAverageDistribution || [],
        nmtPerfectScoreDistribution: data.nmtPerfectScoreDistribution || [],
        universityApplicants: new Map(),
        specialityApplicants: new Map(),
        competitionScoreApplicants: new Map(),
        nmtAverageApplicants: new Map(),
        nmtPerfectApplicants: new Map(),
        priorityApplicants: new Map(),
        priorityDistribution: priorities,
        heatmap,
        network,
        universityCompetition,
        trends: {
            universities: buildFilteredTrend(data.universityDaily, 'label', null),
            specialities: buildFilteredTrend(data.specialityDaily, 'university', null),
            programs: buildFilteredTrend(data.programDaily, 'university', null)
        }
    };
}

function updateUniversityPickerSummary(container) {
    const selected = analyticsUi.selectedUniversities.size;
    const total = analyticsFilterUniversities().length;
    const text = selected === total
        ? `All ${format(total)} universities`
        : `${format(selected)} of ${format(total)} selected`;
    container.querySelectorAll('[data-university-count]').forEach(node => {
        node.textContent = text;
    });
}

function formatCompetitionScore(value) {
    return new Intl.NumberFormat(undefined, {
        maximumFractionDigits: 2
    }).format(Number(value) || 0);
}

function updateScoreRangePreview(container, changedInput) {
    const range = container.querySelector('[data-score-range]');
    if (!range) return;
    const minimumInput = range.querySelector('[data-score-min]');
    const maximumInput = range.querySelector('[data-score-max]');
    if (!minimumInput || !maximumInput) return;
    let minimum = Number(minimumInput.value);
    let maximum = Number(maximumInput.value);
    minimumInput.style.zIndex = changedInput === minimumInput ? '3' : '2';
    maximumInput.style.zIndex = changedInput === maximumInput ? '3' : '2';
    if (minimum > maximum) {
        if (changedInput === minimumInput) maximum = minimum;
        else minimum = maximum;
        minimumInput.value = String(minimum);
        maximumInput.value = String(maximum);
    }
    const absoluteMinimum = Number(range.dataset.scoreMinimum);
    const absoluteMaximum = Number(range.dataset.scoreMaximum);
    const span = Math.max(0.01, absoluteMaximum - absoluteMinimum);
    const start = Math.max(0, Math.min(100,
        (minimum - absoluteMinimum) * 100 / span));
    const end = Math.max(start, Math.min(100,
        (maximum - absoluteMinimum) * 100 / span));
    range.style.setProperty('--score-start', `${start}%`);
    range.style.setProperty('--score-end', `${end}%`);
    const output = range.querySelector('[data-score-range-value]');
    if (output) {
        output.textContent = minimum <= absoluteMinimum && maximum >= absoluteMaximum
            ? 'All scores'
            : `${formatCompetitionScore(minimum)} - ${formatCompetitionScore(maximum)}`;
    }
}

function updatePriorityPickerSummary(container) {
    const priorities = analyticsFilterPriorities();
    const inputs = [...container.querySelectorAll('[data-priority-option]')];
    const selected = inputs.length
        ? inputs.filter(input => input.checked).map(input => Number(input.value))
        : priorities.filter(priority => analyticsUi.selectedPriorities.has(priority));
    const text = selected.length === priorities.length
        ? `All ${format(priorities.length)} priorities`
        : selected.length
            ? selected.join(', ')
            : 'No priorities';
    container.querySelectorAll('[data-priority-count]').forEach(node => {
        node.textContent = text;
    });
}

function analyticsFilterPanel() {
    initializeAnalyticsFilters();
    const dates = analyticsFilterDates();
    const universities = analyticsFilterUniversities();
    const capabilities = analyticsCapabilities();
    const undatedOnly = dates.length === 1 && dates[0] === 'undated';
    const scoreSupported = capabilities.competitionScoreFilter !== false;
    const prioritySupported = capabilities.priorityFilter !== false;
    if (!dates.length) {
        return '<div class="analytics-empty-filter">Date filtering is unavailable because no valid first-observed dates exist.</div>';
    }
    const selected = analyticsUi.selectedUniversities.size;
    const selectedText = selected === universities.length
        ? `All ${format(universities.length)} universities`
        : `${format(selected)} of ${format(universities.length)} selected`;
    const priorities = analyticsFilterPriorities();
    const selectedPriorityValues = priorities.filter(priority =>
        analyticsUi.selectedPriorities.has(priority)
    );
    const priorityText = selectedPriorityValues.length === priorities.length
        ? `All ${format(priorities.length)} priorities`
        : selectedPriorityValues.length
            ? selectedPriorityValues.join(', ')
            : 'No priorities';
    const priorityOptions = priorities.map(priority => `
        <label class="priority-option">
            <input type="checkbox" data-priority-option value="${priority}"
                ${analyticsUi.selectedPriorities.has(priority) ? 'checked' : ''}>
            <span>${priority}</span>
        </label>
    `).join('');
    const scoreFacts = analyticsFilterData().applicationFacts || {};
    const scoreMin = Number(scoreFacts.minimumScore);
    const scoreMax = Number(scoreFacts.maximumScore);
    const scoreMinimum = Number.isFinite(scoreMin) ? Math.floor(scoreMin) : 0;
    const scoreMaximum = Number.isFinite(scoreMax) && scoreMax > scoreMinimum
        ? Math.ceil(scoreMax) : scoreMinimum + 1;
    const selectedScoreMinimum = analyticsUi.minimumCompetitionScore === ''
        ? scoreMinimum
        : Math.max(scoreMinimum, Math.min(scoreMaximum,
            Math.round(Number(analyticsUi.minimumCompetitionScore))));
    const selectedScoreMaximum = analyticsUi.maximumCompetitionScore === ''
        ? scoreMaximum
        : Math.max(selectedScoreMinimum, Math.min(scoreMaximum,
            Math.round(Number(analyticsUi.maximumCompetitionScore))));
    const scoreSpan = Math.max(1, scoreMaximum - scoreMinimum);
    const scoreStart = (selectedScoreMinimum - scoreMinimum) * 100 / scoreSpan;
    const scoreEnd = (selectedScoreMaximum - scoreMinimum) * 100 / scoreSpan;
    const scoreRangeText = selectedScoreMinimum <= scoreMinimum && selectedScoreMaximum >= scoreMaximum
        ? 'All scores'
        : `${formatCompetitionScore(selectedScoreMinimum)} - ${formatCompetitionScore(selectedScoreMaximum)}`;
    const options = universities.map(university => `
        <label class="university-option" data-search="${escapeHtml(university.toLocaleLowerCase())}">
            <input type="checkbox" data-university-option value="${escapeHtml(university)}" ${analyticsUi.selectedUniversities.has(university) ? 'checked' : ''}>
            <span>${escapeHtml(university)}</span>
        </label>
    `).join('');
    return `<div class="analytics-filter-panel">
        ${undatedOnly ? `<div class="analytics-date-field"><span>Period</span><strong>Undated snapshot</strong></div>` : `
        <label class="analytics-date-field">From
            <input type="date" data-date-start min="${dates[0]}" max="${dates[dates.length - 1]}" value="${analyticsUi.startDate}">
        </label>
        <label class="analytics-date-field">To
            <input type="date" data-date-end min="${dates[0]}" max="${dates[dates.length - 1]}" value="${analyticsUi.endDate}">
        </label>
        `}
        <details class="university-picker">
            <summary><span>Universities</span><strong class="university-picker-count" data-university-count>${selectedText}</strong></summary>
            <div class="university-menu">
                <input class="university-search" type="search" data-university-search placeholder="Search universities...">
                <div class="university-list">${options}</div>
                <div class="university-actions">
                    <button type="button" data-universities-all>Select all</button>
                    <button type="button" data-universities-none>Clear</button>
                    <button type="button" class="analytics-filter-apply" data-apply-universities>Apply selection</button>
                </div>
            </div>
        </details>
        <div class="analytics-filter-summary">
            <strong>${analyticsUi.startDate} — ${analyticsUi.endDate}</strong>
            <span data-university-count>${selectedText}</span>
            <button type="button" data-reset-filters>Reset filters</button>
        </div>
        <div class="analytics-application-filters">
            <span class="analytics-application-filter-title">Application filters</span>
            <div class="analytics-score-range" ${scoreSupported ? '' : 'hidden'} role="group" aria-label="Competition score range"
                    data-score-range data-score-minimum="${scoreMinimum}" data-score-maximum="${scoreMaximum}"
                    style="--score-start:${scoreStart}%;--score-end:${scoreEnd}%">
                <div class="analytics-score-range-head">
                    <span>Competition score</span>
                    <strong data-score-range-value>${scoreRangeText}</strong>
                </div>
                <div class="analytics-dual-range">
                    <div class="analytics-dual-range-track" aria-hidden="true"></div>
                    <input type="range" step="1" min="${scoreMinimum}" max="${scoreMaximum}"
                        value="${selectedScoreMinimum}" aria-label="Minimum competition score" data-score-min>
                    <input type="range" step="1" min="${scoreMinimum}" max="${scoreMaximum}"
                        value="${selectedScoreMaximum}" aria-label="Maximum competition score" data-score-max>
                </div>
            </div>
            <details class="priority-picker" ${prioritySupported ? '' : 'hidden'}>
                <summary><span>Priorities</span><strong data-priority-count>${priorityText}</strong></summary>
                <div class="priority-menu">
                    <div class="priority-list">${priorityOptions}</div>
                    <div class="priority-actions">
                        <button type="button" data-priorities-all>Select all</button>
                        <button type="button" data-priorities-none>Clear</button>
                        <button type="button" data-close-priorities>Done</button>
                    </div>
                </div>
            </details>
            <button type="button" class="analytics-filter-apply" data-apply-application-filters
                ${scoreSupported || prioritySupported ? '' : 'hidden'}>Apply filters</button>
        </div>
    </div>`;
}

function renderAnalytics() {
    initializeAnalyticsFilters();
    const view = buildFilteredAnalytics();
    activeAnalyticsView = view;
    const universities = view.universities || [];
    const specialities = view.specialities || [];
    const scores = view.scoreDistribution || [];
    const nmtAverages = view.nmtAverageDistribution || [];
    const nmtPerfectScores = view.nmtPerfectScoreDistribution || [];
    const priorities = view.priorityDistribution || [];
    const overview = view.overview || {};
    const capabilities = analyticsCapabilities();
    const selectedCount = analyticsUi.selectedUniversities.size;
    const container = document.querySelector('#analyticsBody');
    container.innerHTML = `
        <div class="analytics-workspace" data-density="${analyticsUi.density}">
            <header class="analytics-toolbar ${analyticsUi.toolbarCollapsed ? 'is-collapsed' : ''}" aria-label="Analytics controls">
                <div class="analytics-toolbar-heading">
                    <div class="analytics-toolbar-brand">
                        <span class="analytics-eyebrow">Local database · date-aware analytics</span>
                        <strong>Analytics workspace</strong>
                        <small>Every chart is recalculated for the selected dates and universities</small>
                    </div>
                    <button type="button" class="analytics-toolbar-toggle" data-analytics-toolbar-toggle
                        aria-expanded="${!analyticsUi.toolbarCollapsed}"
                        aria-label="${analyticsUi.toolbarCollapsed ? 'Expand Analytics workspace controls' : 'Collapse Analytics workspace controls'}"
                        title="${analyticsUi.toolbarCollapsed ? 'Expand controls' : 'Collapse controls'}"></button>
                </div>
                <div class="analytics-toolbar-content">
                    <nav class="analytics-jumps" aria-label="Analytics sections">
                        <button type="button" data-jump-section="overview">01 Overview</button>
                        <button type="button" data-jump-section="rankings">02 Rankings</button>
                        <button type="button" data-jump-section="relationships">03 Relationships</button>
                        <button type="button" data-jump-section="comparison">04 Comparison</button>
                        ${capabilities.dateTrends ? '<button type="button" data-jump-section="growth">05 Growth</button>' : ''}
                    </nav>
                    <div class="analytics-settings">
                        <label>Zoom <select data-analytics-zoom><option value="80" ${analyticsUi.zoom === 80 ? 'selected' : ''}>80%</option><option value="90" ${analyticsUi.zoom === 90 ? 'selected' : ''}>90%</option><option value="100" ${analyticsUi.zoom === 100 ? 'selected' : ''}>100%</option><option value="110" ${analyticsUi.zoom === 110 ? 'selected' : ''}>110%</option><option value="125" ${analyticsUi.zoom === 125 ? 'selected' : ''}>125%</option><option value="150" ${analyticsUi.zoom === 150 ? 'selected' : ''}>150%</option></select></label>
                        <label>Density <select data-analytics-density><option value="compact" ${analyticsUi.density === 'compact' ? 'selected' : ''}>Compact</option><option value="comfortable" ${analyticsUi.density === 'comfortable' ? 'selected' : ''}>Comfortable</option><option value="spacious" ${analyticsUi.density === 'spacious' ? 'selected' : ''}>Spacious</option></select></label>
                        <label><input type="checkbox" data-analytics-labels ${analyticsUi.fullLabels ? 'checked' : ''}> Full labels</label>
                        <button type="button" data-expand-all>Expand all</button>
                        <button type="button" data-reset-analytics>Reset view</button>
                    </div>
                </div>
                ${analyticsFilterPanel()}
            </header>
            <div class="analytics-intro">${analyticsUi.startDate === 'undated' ? `Showing ${format(overview.applications || 0)} applications in an undated imported snapshot for ${format(overview.universities || 0)} selected universities. Date filters and trends are unavailable for this dataset.` : `Showing ${format(overview.applications || 0)} applications first observed from ${analyticsUi.startDate || '&mdash;'} through ${analyticsUi.endDate || '&mdash;'} for ${format(overview.universities || 0)} selected universities; ${format(overview.activeUniversities || 0)} have applications in that range. Dates are first observations in the supplied extract, not official submission timestamps.`}</div>
            ${selectedCount ? '' : '<div class="analytics-empty-filter">Select at least one university and press Apply selection.</div>'}
            ${analyticsSection('overview', 'Overview', 'Headline indicators for the active date range and university set.', overviewCards(overview))}
            ${analyticsSection('rankings', 'Rankings & distributions', 'All six charts are recalculated from the current filters; click a row to view matching applicants.', `<div class="analytics-grid">
                ${analyticsCard('University ranking', 'All selected universities by applications; the first rows are visible and the rest can be scrolled. Click a row to view applicants.', analyticsBars(universities.map(row => ({...row, analyticsDrilldown: 'university', analyticsDrilldownKey: row.label})), 'applications', format, true, true))}
                ${analyticsCard('Speciality ranking', 'All specialities by applications; scroll for the remaining rows. Click a row to view applicants.', analyticsBars(specialities.map(row => ({...row, analyticsDrilldown: 'speciality', analyticsDrilldownKey: row.label})), 'applications', format, true, true))}
                ${analyticsCard('Score distribution', 'Competition-score buckets of 10 points in the range. Click a row to view applicants.', analyticsBars(scores.map(row => ({...row, analyticsDrilldown: 'competition-score', analyticsDrilldownKey: row.label})), 'applications'))}
                ${analyticsCard('Average NMT score distribution', 'People by their average score across NMT subjects, in 10-point buckets. Click a row to view applicants.', analyticsBars(nmtAverages.map(row => ({...row, analyticsDrilldown: 'nmt-average', analyticsDrilldownKey: row.label})), 'people'))}
                ${analyticsCard('NMT 200-score subjects', 'People with a score of 200 in at least the stated number of NMT subjects. Click a row to view applicants.', analyticsBars(nmtPerfectScores.map((row, index) => ({...row, analyticsDrilldown: 'nmt-perfect', analyticsDrilldownKey: String(index + 1)})), 'people'))}
                ${analyticsCard('Priority distribution', 'Applications by stated priority in the range. Click a row to view applicants.', analyticsBars(priorities.map(row => ({...row, label: `Priority ${row.priority}`, analyticsDrilldown: 'priority', analyticsDrilldownKey: String(row.priority)})), 'applications'))}
            </div>`) }            ${analyticsSection('relationships', 'Relationships', 'All relationship views use only the selected universities and dates.', `<div class="analytics-grid">
                ${analyticsCard('University × speciality heatmap', 'All selected universities against all specialities. Scroll vertically and horizontally; hover for full labels.', heatmapChart(view.heatmap || {}), true)}
                ${analyticsCard('University ↔ university competition', 'Applicants, node audiences, links, and overlap shares are recalculated from applications inside the selected dates. Click a university to inspect its competitors.', universityCompetitionChart(view.universityCompetition || {}), true)}
                ${analyticsCard('Complete university network', 'All selected universities; node sizes, links, and overlap shares use the same selected-date application cohort. Zoom, pan, search, or click a node.', allUniversityNetworkChart(view.universityCompetition || {}), true)}
                ${analyticsCard('University ↔ program network', 'University names are shown only on the left; the right side contains program names only.', networkChart(view.network || []), true)}
            </div>`) }
            ${analyticsSection('comparison', 'Distribution & comparison', 'Funding and speciality structure for the active filters.', `<div class="analytics-grid">
                ${analyticsCard('Budget / contract', 'Filtered applications marked for budget versus contract.', stackedFunding(universities))}
                ${analyticsCard('Speciality treemap', 'Area and printed percentages show the filtered application share.', treeMap(specialities))}
            </div>`) }
            ${capabilities.dateTrends ? analyticsSection('growth', 'Growth & trends', 'Totals cover the selected range; rank change compares positive-application ranks on the first and last dates; daily apps change is the last selected date minus the preceding selected date.', `<div class="analytics-grid">
                ${trendTable('University growth', (view.trends || {}).universities)}
                ${trendTable('Speciality growth', (view.trends || {}).specialities)}
                ${trendTable('Program growth', (view.trends || {}).programs)}
            </div>`) : ''}
        </div>`;
    applyAnalyticsSettings(container.querySelector('.analytics-workspace'));
    if (analyticsUi.maximizedCard) {
        const maximized = [...container.querySelectorAll('.analytics-card')]
            .find(card => card.dataset.cardTitle === analyticsUi.maximizedCard);
        if (maximized) {
            maximized.classList.add('is-maximized');
            const action = maximized.querySelector('[data-card-action="maximize"]');
            action.textContent = 'Exit full view';
            action.title = 'Return this chart to the grid';
        } else {
            analyticsUi.maximizedCard = '';
        }
    }
    fitTreemapLabels(container);
    bindAnalyticsControls(container);
    scheduleAllUniversityNetwork(
        container,
        view.universityCompetition || {}
    );
}
        function sourceMoment(date, slot) {
            return [date, slot]
                .map(value => String(value || '').trim())
                .filter(Boolean)
                .join(' ');
        }

        function identityKeys(person) {
            if ((person.signatureIds || []).length) {
                return person.signatureIds;
            }

            return Array.from(
                {length: person.identityCount || 0},
                (_, index) => `${person.id}:${index}`
            );
        }

        function mergeDailySignatureIds(people) {
            const dates = new Map();

            for (const person of people) {
                for (const [date, signatureIds] of Object.entries(
                    person.dailySignatureIds || {}
                )) {
                    const values = dates.get(date) || new Set();

                    for (const id of signatureIds || []) {
                        values.add(id);
                    }

                    dates.set(date, values);
                }
            }

            return Object.fromEntries(
                [...dates.entries()]
                    .sort(([left], [right]) =>
                        left.localeCompare(right)
                    )
                    .map(([date, values]) => [
                        date,
                        [...values].sort((left, right) =>
                            left - right
                        )
                    ])
            );
        }

        function createMergedPerson(members, index) {
            const ordered = [...members].sort(
                (left, right) => left.id - right.id
            );
            const representative = ordered[0];
            const strongest = ordered.reduce(
                (best, person) =>
                    (person.similarityPercent || 0)
                        > (best.similarityPercent || 0)
                        ? person
                        : best,
                representative
            );
            const shortName = representative.name.replace(
                /^\d+-/,
                ''
            );

            return {
                id: `merged-${index}`,
                merged: true,
                memberIds: ordered.map(person => person.id),
                memberNames: ordered.map(person => person.name),
                name: `${shortName} · ${formatProfiles(
                    ordered.length
                )}`,
                searchNames: ordered.map(person => person.name),
                identityCount: uniqueValues(
                    ordered.flatMap(identityKeys)
                ).length,
                applications: ordered.reduce(
                    (total, person) =>
                        total + (person.applications || 0),
                    0
                ),
                offers: uniqueValues(
                    ordered.flatMap(person =>
                        person.offerIds || []
                    )
                ).length,
                possibleDuplicate: ordered.some(person =>
                    person.possibleDuplicate
                ),
                strictSubsetMatch: ordered.some(person =>
                    person.strictSubsetMatch
                ),
                subjectCounts: uniqueValues(
                    ordered.flatMap(person =>
                        person.subjectCounts || []
                    )
                ).sort((left, right) => left - right),
                scorePreview: strongest.scorePreview,
                signatureIds: uniqueValues(
                    ordered.flatMap(identityKeys)
                ),
                dailySignatureIds:
                    mergeDailySignatureIds(ordered),
                offerIds: uniqueValues(
                    ordered.flatMap(person =>
                        person.offerIds || []
                    )
                ),
                institutionIds: uniqueValues(
                    ordered.flatMap(person =>
                        person.institutionIds || []
                    )
                ),
                specialityIds: uniqueValues(
                    ordered.flatMap(person =>
                        person.specialityIds || []
                    )
                ),
                studyFormIds: uniqueValues(
                    ordered.flatMap(person =>
                        person.studyFormIds || []
                    )
                ),
                priorities: uniqueValues(
                    ordered.flatMap(person =>
                        person.priorities || []
                    )
                ).sort((left, right) => left - right),
                hasBudget: ordered.some(person =>
                    person.hasBudget
                ),
                hasContract: ordered.some(person =>
                    person.hasContract
                ),
                similarityPercent:
                    strongest.similarityPercent,
                similarityReasons:
                    strongest.similarityReasons || [],
                similarityGroupSize: ordered.length
            };
        }

        function buildMergedPeople() {
            const parent = new Map(
                report.people.map(person => [person.id, person.id])
            );

            const find = id => {
                let root = id;

                while (parent.get(root) !== root) {
                    root = parent.get(root);
                }

                let current = id;
                while (parent.get(current) !== current) {
                    const next = parent.get(current);
                    parent.set(current, root);
                    current = next;
                }

                return root;
            };

            const join = (left, right) => {
                const leftRoot = find(left);
                const rightRoot = find(right);

                if (leftRoot !== rightRoot) {
                    parent.set(rightRoot, leftRoot);
                }
            };

            for (const person of report.people) {
                const target = person.similarityTargetId;

                if (
                    (person.similarityPercent || 0)
                        >= mergeThreshold
                    && parent.has(target)
                ) {
                    join(person.id, target);
                }
            }

            const groups = new Map();

            for (const person of report.people) {
                const root = find(person.id);
                const members = groups.get(root) || [];
                members.push(person);
                groups.set(root, members);
            }

            let mergedIndex = 0;
            return [...groups.values()].map(members =>
                members.length === 1
                    ? members[0]
                    : createMergedPerson(
                        members,
                        mergedIndex++
                    )
            );
        }

        function calculateMergedStats(people) {
            return {
                exactIdentities: people.reduce(
                    (total, person) =>
                        total + identityKeys(person).length,
                    0
                ),
                uniqueNames: people.length,
                multiple: people.filter(person =>
                    person.identityCount > 1
                ).length,
                mergedProfiles: report.people.length
                    - people.length,
                mergedGroups: people.filter(person =>
                    person.merged
                ).length
            };
        }

        function mergedDailyRows(people) {
            const rows = new Map(
                (report.summary.dailyFirstSeen || []).map(day => [
                    day.date,
                    {
                        ...day,
                        uniqueIdentities: 0,
                        uniqueNames: 0
                    }
                ])
            );

            for (const person of people) {
                const signatureFirstDate = new Map();
                for (const [date, signatureIds] of Object.entries(
                    person.dailySignatureIds || {}
                )) {
                    for (const signatureId of uniqueValues(signatureIds || [])) {
                        const previous = signatureFirstDate.get(signatureId);
                        if (!previous || String(date) < String(previous)) {
                            signatureFirstDate.set(signatureId, date);
                        }
                    }
                }
                const firstNameDate = [...signatureFirstDate.values()]
                    .sort((left, right) => String(left).localeCompare(String(right)))[0];
                const nameDay = rows.get(firstNameDate);
                if (nameDay) nameDay.uniqueNames++;
                for (const date of signatureFirstDate.values()) {
                    const day = rows.get(date);
                    if (day) day.uniqueIdentities++;
                }
            }

            return [...rows.values()].sort((left, right) =>
                String(left.date).localeCompare(String(right.date))
            );
        }

        function averagesPerPerson() {
            if (mergeSimilar && mergedStats) {
                const people = displayedPeople.length;
                const applications = displayedPeople.reduce(
                    (total, person) =>
                        total + (person.applications || 0),
                    0
                );
                const priorities = displayedPeople.reduce(
                    (total, person) => total + uniqueValues(
                        person.priorities || []
                    ).length,
                    0
                );

                return {
                    applications: people
                        ? applications / people
                        : 0,
                    priorities: people
                        ? priorities / people
                        : 0
                };
            }

            const people = Number(
                report.summary.exactIdentities || 0
            );

            return {
                applications: people
                    ? Number(
                        report.summary.applicationsWithIdentity
                        || 0
                    ) / people
                    : 0,
                priorities: people
                    ? Number(
                        report.summary.priorityAssignments || 0
                    ) / people
                    : 0
            };
        }

        function renderStats() {
            const source = mergeSimilar
                ? mergedStats
                : report.summary;
            const averages = averagesPerPerson();
            const stats = mergeSimilar
                ? [
                    ['Точних наборів результатів',
                        source.exactIdentities],
                    ['Об’єднаних профілів',
                        source.uniqueNames],
                    ['Профілів із кількома наборами',
                        source.multiple],
                    ['Об’єднано профілів',
                        source.mergedProfiles],
                    ['Заяв', report.summary.applications],
                    ['Сер. заяв на людину',
                        averages.applications, true],
                    ['Опрацьованих конкурсних пропозицій',
                        report.summary.completedOffers],
                    ['Закладів освіти',
                        report.summary.institutions],
                    ['Без повної ознаки',
                        report.summary.applicationsWithoutIdentity]
                ]
                : [
                    ['Точних ідентичностей',
                        report.summary.exactIdentities],
                    ['Унікальних ПІБ',
                        report.summary.uniqueNames],
                    ['ПІБ із кількома наборами',
                        report.summary.namesWithMultipleSignatures],
                    ['Профілів зі схожістю ≥ 70%',
                        report.summary.similarityCandidates],
                    ['Заяв', report.summary.applications],
                    ['Сер. заяв на людину',
                        averages.applications, true],
                    ['Опрацьованих конкурсних пропозицій',
                        report.summary.completedOffers],
                    ['Закладів освіти',
                        report.summary.institutions],
                    ['Без повної ознаки',
                        report.summary.applicationsWithoutIdentity]
                ];

            document.querySelector('#stats').innerHTML =
                stats.map(([label, value, fractional]) => `
                    <div class="stat">
                        <div class="value">
                            ${fractional
                                ? formatAverage(value)
                                : format(value)}
                        </div>
                        <div class="label">
                            ${escapeHtml(label)}
                        </div>
                    </div>
                `).join('');

            const status = document.querySelector(
                '#mergeStatus'
            );
            status.hidden = !mergeSimilar;
            status.textContent = mergeSimilar
                ? `Режим об’єднання: ${formatProfiles(
                    mergedStats.mergedProfiles
                )} зведено у ${format(
                    mergedStats.mergedGroups
                )} ${ukrainianPlural(
                    mergedStats.mergedGroups,
                    'групу',
                    'групи',
                    'груп'
                )} зі схожістю від ${
                    mergeThreshold
                }%.`
                : '';
        }

        function rebuildDisplayedPeople() {
            displayedPeople = mergeSimilar
                ? buildMergedPeople()
                : [...report.people];
            mergedStats = mergeSimilar
                ? calculateMergedStats(displayedPeople)
                : null;
            renderStats();
            applyFilters();
        }

        function populateFacetSelect(
            selector,
            values
        ) {
            const select = document.querySelector(selector);
            const options = values
                .map((label, id) => ({id, label}))
                .sort((left, right) =>
                    left.label.localeCompare(
                        right.label,
                        'uk'
                    )
                );

            for (const item of options) {
                const option = document.createElement(
                    'option'
                );
                option.value = String(item.id);
                option.textContent = item.label;
                select.append(option);
            }
        }

        populateFacetSelect(
            '#institutionFilter',
            facets.institutions
        );
        populateFacetSelect(
            '#specialityFilter',
            facets.specialities
        );
        populateFacetSelect(
            '#studyFormFilter',
            facets.studyForms
        );

        const availablePriorities = new Set();

        for (const person of report.people) {
            for (const priority of person.priorities || []) {
                availablePriorities.add(priority);
            }
        }

        for (const priority of [...availablePriorities]
            .sort((left, right) => left - right)) {
            const option = document.createElement('option');
            option.value = String(priority);
            option.textContent = `Пріоритет ${priority}`;
            document.querySelector('#priorityFilter')
                .append(option);
        }

        function matchesFilter(person, filter) {
            if (filter === 'multiple') {
                return person.possibleDuplicate;
            }

            if (filter === 'similar') {
                return (person.similarityPercent || 0) >= 70;
            }

            if (filter === 'subset') {
                return person.strictSubsetMatch;
            }

            if (filter === 'single') {
                return !person.possibleDuplicate;
            }

            if (filter === 'has3') {
                return person.subjectCounts.includes(3);
            }

            if (filter === 'has4') {
                return person.subjectCounts.some(
                    count => count >= 4
                );
            }

            return true;
        }

        function selectedFacet(selector) {
            const value = document.querySelector(selector)
                .value;

            return value === '' ? null : Number(value);
        }

        function hasFacet(person, key, selected) {
            return selected === null
                || (person[key] || []).includes(selected);
        }

        function facetSearchValues(person) {
            const result = [];

            for (const [key, dictionary] of [
                ['institutionIds', facets.institutions],
                ['specialityIds', facets.specialities],
                ['studyFormIds', facets.studyForms]
            ]) {
                for (const id of person[key] || []) {
                    if (dictionary[id]) {
                        result.push(dictionary[id]);
                    }
                }
            }

            return result;
        }

        function matchesSearch(person, query) {
            if (!query) return true;

            return [
                person.name,
                ...(person.searchNames || []),
                person.scorePreview,
                ...facetSearchValues(person)
            ].some(value =>
                String(value || '')
                    .toLocaleLowerCase('uk-UA')
                    .includes(query)
            );
        }

        function applyFilters() {
            const query =
                document.querySelector('#search')
                    .value
                    .trim()
                    .toLocaleLowerCase('uk-UA');

            const filter =
                document.querySelector('#filter')
                    .value;

            const institution = selectedFacet(
                '#institutionFilter'
            );
            const speciality = selectedFacet(
                '#specialityFilter'
            );
            const studyForm = selectedFacet(
                '#studyFormFilter'
            );
            const priority = selectedFacet(
                '#priorityFilter'
            );
            const funding = document.querySelector(
                '#fundingFilter'
            ).value;

            filtered = displayedPeople.filter(person =>
                matchesSearch(person, query)
                && matchesFilter(person, filter)
                && hasFacet(
                    person,
                    'institutionIds',
                    institution
                )
                && hasFacet(
                    person,
                    'specialityIds',
                    speciality
                )
                && hasFacet(
                    person,
                    'studyFormIds',
                    studyForm
                )
                && (
                    priority === null
                    || (person.priorities || [])
                        .includes(priority)
                )
                && (
                    funding === 'all'
                    || (
                        funding === 'budget'
                        && person.hasBudget
                    )
                    || (
                        funding === 'contract'
                        && person.hasContract
                    )
                )
            );

            const sort =
                document.querySelector('#sort').value;

            filtered.sort((a, b) => {
                if (sort === 'similarity') {
                    return (b.similarityPercent || 0)
                            - (a.similarityPercent || 0)
                        || b.applications - a.applications
                        || a.name.localeCompare(
                            b.name,
                            'uk'
                        );
                }

                if (sort === 'applications') {
                    return b.applications - a.applications
                        || a.name.localeCompare(
                            b.name,
                            'uk'
                        );
                }

                if (sort === 'identities') {
                    return b.identityCount - a.identityCount
                        || b.applications - a.applications
                        || a.name.localeCompare(
                            b.name,
                            'uk'
                        );
                }

                return a.name.localeCompare(
                    b.name,
                    'uk'
                );
            });

            page = 1;
            render();
        }

        function similarityExplanation(person) {
            const lines = [
                `Оцінка схожості: ${person.similarityPercent}%`
            ];

            if (person.merged) {
                lines.push(`Об’єднано ${formatProfiles(
                    person.memberIds.length
                )}`);
            } else if (person.similarityTargetName) {
                lines.push(
                    `Найкращий збіг: ${person.similarityTargetName}`
                );
            } else {
                lines.push(
                    'Порівнюються набори всередині цього профілю.'
                );
            }

            for (const reason of
                    person.similarityReasons || []) {
                lines.push(`• ${reason}`);
            }

            lines.push(
                '',
                'Це пояснювана евристична оцінка, а не офіційне підтвердження особи.'
            );

            return lines.join('\n');
        }

        function similarityBadge(person) {
            if (!Number.isFinite(person.similarityPercent)) {
                return '<span class="muted">—</span>';
            }

            const tone = person.similarityPercent >= 85
                ? 'good'
                : person.similarityPercent >= 70
                    ? 'warn'
                    : 'danger';
            const explanation = similarityExplanation(person);

            return `
                <span class="badge ${tone} similarity-badge"
                      tabindex="0"
                      data-tooltip="${escapeHtml(explanation)}"
                      aria-label="${escapeHtml(explanation)}">
                    ${person.similarityPercent}%
                </span>
            `;
        }

        function rowBadges(person) {
            const badges = [];

            if (person.strictSubsetMatch) {
                badges.push(
                    '<span class="badge good">'
                    + 'набір входить до іншого'
                    + '</span>'
                );
            } else if (person.possibleDuplicate) {
                badges.push(
                    '<span class="badge warn">'
                    + 'потрібна перевірка'
                    + '</span>'
                );
            }

            return badges.join('');
        }

        function render() {
            const pages = Math.max(
                1,
                Math.ceil(filtered.length / pageSize)
            );

            page = Math.min(page, pages);

            const start = (page - 1) * pageSize;
            const rows = filtered.slice(
                start,
                start + pageSize
            );

            document.querySelector('#people').innerHTML =
                rows.map((person, index) => `
                    <tr data-row="${index}">
                        <td>
                            <div class="name">
                                ${escapeHtml(person.name)}
                            </div>
                            <div>${rowBadges(person)}</div>
                        </td>
                        <td>${similarityBadge(person)}</td>
                        <td>
                            <span class="pill">
                                ${format(person.identityCount)}
                            </span>
                        </td>
                        <td>
                            ${format(person.applications)}
                        </td>
                        <td>
                            ${format(person.offers)}
                        </td>
                        <td class="scores">
                            ${escapeHtml(
                                person.scorePreview
                            )}
                        </td>
                    </tr>
                `).join('');

            document.querySelector('#empty').hidden =
                rows.length !== 0;

            document.querySelector('#pageInfo')
                .textContent =
                `Сторінка ${page} з ${pages} · `
                + `${format(filtered.length)} ПІБ`;

            document.querySelector('#prev').disabled =
                page <= 1;

            document.querySelector('#next').disabled =
                page >= pages;

            document.querySelectorAll('#people tr')
                .forEach(row => {
                    row.addEventListener(
                        'click',
                        () => openPerson(
                            rows[Number(row.dataset.row)]
                        )
                    );
                });
        }

        const chunkPromises = new Map();

        function loadChunk(number) {
            if (
                window.EDBO_CHUNKS
                && window.EDBO_CHUNKS[number]
            ) {
                return Promise.resolve(
                    window.EDBO_CHUNKS[number]
                );
            }

            if (chunkPromises.has(number)) {
                return chunkPromises.get(number);
            }

            const promise = new Promise(
                (resolve, reject) => {
                    const script =
                        document.createElement('script');

                    script.src =
                        `chunks/people-${number}.js`;

                    script.onload = () => resolve(
                        window.EDBO_CHUNKS[number]
                    );

                    script.onerror = reject;
                    document.body.append(script);
                }
            );

            chunkPromises.set(number, promise);
            return promise;
        }

        function duplicateNotice(person, entry) {
            if (entry.merged) {
                return `
                    <div class="notice">
                        <strong>Об’єднаний профіль.</strong>
                        Показано ${formatProfiles(
                            entry.memberIds.length
                        )} зі схожістю від
                        ${mergeThreshold}% як один запис.
                        <div class="similarity-reasons">
                            ${entry.memberNames.map(name => `
                                <div>${escapeHtml(name)}</div>
                            `).join('')}
                        </div>
                        <div class="muted"
                             style="margin-top:10px">
                            Це впливає лише на відображення та
                            статистику звіту. Вихідні дані SQLite
                            не змінюються.
                        </div>
                    </div>
                `;
            }

            if (Number.isFinite(entry.similarityPercent)) {
                const related = entry.similarityTargetName
                    ? `
                        <div class="related-match">
                            Найкращий пов’язаний запис:
                            <strong>${escapeHtml(
                                entry.similarityTargetName
                            )}</strong>
                            <button type="button"
                                    data-related-id="${
                                        entry.similarityTargetId
                                    }">
                                Відкрити пов’язаний запис
                            </button>
                        </div>
                    `
                    : '';

                return `
                    <div class="notice">
                        <strong>
                            Оцінка схожості:
                            ${entry.similarityPercent}%
                        </strong>
                        <ul class="similarity-reasons">
                            ${(entry.similarityReasons || [])
                                .map(reason => `
                                    <li>${escapeHtml(reason)}</li>
                                `).join('')}
                        </ul>
                        ${related}
                        <div class="muted"
                             style="margin-top:10px">
                            Це пояснювана евристична оцінка,
                            а не офіційне підтвердження особи.
                            Записи автоматично не об’єднуються.
                        </div>
                    </div>
                `;
            }

            if (person.strictSubsetMatch) {
                return `
                    <div class="notice">
                        <strong>Один набір результатів є
                        частиною іншого.</strong> Це може бути
                        одна людина з результатами різних років.
                    </div>
                `;
            }

            if (person.possibleDuplicate) {
                return `
                    <div class="notice">
                        <strong>Однакове ПІБ має кілька різних
                        наборів результатів.</strong> Це може
                        бути одна людина з різними роками НМТ,
                        але також це можуть бути різні тезки.
                        Автоматичного об’єднання немає.
                    </div>
                `;
            }

            return '';
        }

        function applicationHtml(application) {
            const firstSeen = sourceMoment(
                application.firstSeenDate,
                application.firstSeenSlot
            );
            const lastChanged = sourceMoment(
                application.lastChangedDate,
                application.lastChangedSlot
            );

            return `
                <article class="application">
                    <h3>
                        ${escapeHtml(
                            application.institution
                            || 'Заклад освіти не визначено'
                        )}
                    </h3>

                    <div>
                        <strong>
                            ${escapeHtml(
                                application.speciality
                            )}
                        </strong>
                    </div>

                    <div class="scores">
                        ${escapeHtml(
                            application.educationProgram
                            || application.offerName
                        )}
                    </div>

                    ${application.sourceName ? `
                        <div class="muted"
                             style="margin-top:7px">
                            Профіль: ${escapeHtml(
                                application.sourceName
                            )}
                        </div>
                    ` : ''}

                    ${firstSeen ? `
                        <div class="muted"
                             style="margin-top:7px">
                            Вперше помічено джерелом:
                            ${escapeHtml(firstSeen)}
                        </div>
                    ` : ''}

                    ${lastChanged ? `
                        <div class="muted"
                             style="margin-top:4px">
                            Востаннє змінено у вигрузці:
                            ${escapeHtml(lastChanged)}
                        </div>
                    ` : ''}

                    <div class="meta">
                        <span class="pill">
                            Пріоритет:
                            ${application.priority ?? '—'}
                        </span>
                        <span class="pill">
                            Бал:
                            ${application.competitionScore
                                ?? '—'}
                        </span>
                        <span class="pill">
                            Місце:
                            ${application.position ?? '—'}
                        </span>
                        <span class="pill">
                            ${application.claimForBudget
                                ? 'Претендує на бюджет'
                                : 'Контракт / без бюджету'}
                        </span>
                    </div>

                    <div style="margin-top:12px">
                        <a href="${escapeHtml(
                            application.url
                        )}"
                           target="_blank"
                           rel="noreferrer">
                            Відкрити пропозицію
                        </a>
                    </div>
                </article>
            `;
        }

        async function loadPerson(entry) {
            const chunk = await loadChunk(entry.chunk);
            return chunk[entry.offset];
        }

        async function mergedPerson(entry) {
            const sources = await Promise.all(
                entry.memberIds.map(id =>
                    loadPerson(peopleById.get(id))
                )
            );
            const identities = new Map();

            for (const source of sources) {
                for (const identity of source.identities) {
                    const existing = identities.get(
                        identity.examSignature
                    ) || {
                        ...identity,
                        applicationsCount: 0,
                        applications: []
                    };

                    const applications = identity.applications
                        .map(application => ({
                            ...application,
                            sourceName: source.name
                        }));

                    existing.applications.push(...applications);
                    existing.applicationsCount +=
                        applications.length;
                    identities.set(
                        identity.examSignature,
                        existing
                    );
                }
            }

            return {
                name: entry.name,
                identityCount: entry.identityCount,
                applicationsCount: entry.applications,
                offersCount: entry.offers,
                identities: [...identities.values()]
            };
        }

        async function openPerson(entry) {
            if (!entry) return;

            const person = entry.merged
                ? await mergedPerson(entry)
                : await loadPerson(entry);

            document.querySelector('#detailName')
                .textContent = person.name;

            document.querySelector('#detailMeta')
                .textContent =
                `${format(person.identityCount)} наборів · `
                + `${format(person.applicationsCount)} заяв · `
                + `${format(person.offersCount)} пропозицій`;

            document.querySelector('#detailBody').innerHTML =
                duplicateNotice(person, entry)
                + person.identities.map(
                    (identity, index) => `
                        <section class="identity">
                            <div class="identity-head">
                                <div>
                                    <div class="name">
                                        Набір ${index + 1}
                                        · ${identity.subjectCount}
                                        предмети
                                    </div>
                                    <div class="scores">
                                        ${escapeHtml(
                                            identity.scores
                                            || identity
                                                .examSignature
                                        )}
                                    </div>
                                </div>
                                <span class="pill">
                                    confidence ${Number(
                                        identity.confidence
                                    ).toFixed(2)}
                                </span>                                            <span class="pill">
                                    ${format(
                                        identity
                                            .applicationsCount
                                    )} заяв
                                </span>
                            </div>
                            ${identity.applications.map(
                                applicationHtml
                            ).join('')}
                        </section>
                    `
                ).join('');

            const relatedButton = document.querySelector(
                '[data-related-id]'
            );

            if (relatedButton) {
                relatedButton.addEventListener(
                    'click',
                    () => {
                        document.querySelector('#details')
                            .close();
                        openPerson(
                            peopleById.get(Number(
                                relatedButton.dataset.relatedId
                            ))
                        );
                    }
                );
            }

            document.querySelector('#details').showModal();
        }

        const similarityTooltip = document.querySelector(
            '#similarityTooltip'
        );

        function positionTooltip(clientX, clientY) {
            const gap = 14;
            const maximumLeft = window.innerWidth
                - similarityTooltip.offsetWidth
                - 12;
            const maximumTop = window.innerHeight
                - similarityTooltip.offsetHeight
                - 12;

            similarityTooltip.style.left = `${Math.max(
                12,
                Math.min(clientX + gap, maximumLeft)
            )}px`;
            similarityTooltip.style.top = `${Math.max(
                12,
                Math.min(clientY + gap, maximumTop)
            )}px`;
        }

        function showTooltip(target, clientX, clientY) {
            similarityTooltip.textContent =
                target.dataset.tooltip || '';
            similarityTooltip.classList.add('visible');
            similarityTooltip.setAttribute(
                'aria-hidden',
                'false'
            );
            positionTooltip(clientX, clientY);
        }

        function hideTooltip() {
            similarityTooltip.classList.remove('visible');
            similarityTooltip.setAttribute(
                'aria-hidden',
                'true'
            );
        }

        document.addEventListener('pointerover', event => {
            const target = event.target.closest?.(
                '.similarity-badge'
            );

            if (target) {
                showTooltip(
                    target,
                    event.clientX,
                    event.clientY
                );
            }
        });

        document.addEventListener('pointermove', event => {
            if (similarityTooltip.classList
                .contains('visible')) {
                positionTooltip(
                    event.clientX,
                    event.clientY
                );
            }
        });

        document.addEventListener('pointerout', event => {
            if (event.target.closest?.('.similarity-badge')) {
                hideTooltip();
            }
        });

        document.addEventListener('focusin', event => {
            const target = event.target.closest?.(
                '.similarity-badge'
            );

            if (!target) return;

            const rectangle = target.getBoundingClientRect();
            showTooltip(
                target,
                rectangle.left,
                rectangle.bottom
            );
        });

        document.addEventListener('focusout', event => {
            if (event.target.closest?.('.similarity-badge')) {
                hideTooltip();
            }
        });

        let searchTimer;

        document.querySelector('#search')
            .addEventListener('input', () => {
                clearTimeout(searchTimer);
                searchTimer = setTimeout(
                    applyFilters,
                    120
                );
            });

        for (const selector of [
            '#institutionFilter',
            '#specialityFilter',
            '#studyFormFilter',
            '#fundingFilter',
            '#priorityFilter',
            '#filter',
            '#sort'
        ]) {
            document.querySelector(selector)
                .addEventListener('change', applyFilters);
        }

        document.querySelector('#resetFilters')
            .addEventListener('click', () => {
                document.querySelector('#search').value = '';
                document.querySelector(
                    '#institutionFilter'
                ).value = '';
                document.querySelector(
                    '#specialityFilter'
                ).value = '';
                document.querySelector(
                    '#studyFormFilter'
                ).value = '';
                document.querySelector(
                    '#priorityFilter'
                ).value = '';
                document.querySelector(
                    '#fundingFilter'
                ).value = 'all';
                document.querySelector('#filter').value =
                    'all';
                document.querySelector('#sort').value =
                    'name';
                applyFilters();
            });

        document.querySelector('#mergeSimilar')
            .addEventListener('change', event => {
                mergeSimilar = event.target.checked;
                rebuildDisplayedPeople();
            });

        document.querySelector('#prev')
            .addEventListener('click', () => {
                page--;
                render();
            });

        document.querySelector('#next')
            .addEventListener('click', () => {
                page++;
                render();
            });

        document.querySelector('#close')
            .addEventListener(
                'click',
                () => document
                    .querySelector('#details')
                    .close()
            );

        document.querySelector('#openDailyStats')
            .addEventListener('click', () => {
                renderDailyStats();
                document.querySelector('#dailyStats')
                    .showModal();
            });

        document.querySelector('#closeDailyStats')
            .addEventListener(
                'click',
                () => document
                    .querySelector('#dailyStats')
                    .close()
            );

        document.querySelector('#openPriorityStats')
            .addEventListener('click', () => {
                renderPriorityStats();
                document.querySelector('#priorityStats')
                    .showModal();
            });

        document.querySelector('#closePriorityStats')
            .addEventListener(
                'click',
                () => document
                    .querySelector('#priorityStats')
                    .close()
            );

        document.querySelector('#openAnalytics')
            .addEventListener('click', () => {
                renderAnalytics();
                document.querySelector('#analytics').showModal();
            });

        document.querySelector('#closeAnalytics')
            .addEventListener('click', () => document
                .querySelector('#analytics').close());


        document.querySelector('#openPresentation')
            .addEventListener('click', () => {
                renderPresentation();
                document.querySelector('#presentation')
                    .showModal();
            });

        document.querySelector('#closePresentation')
            .addEventListener(
                'click',
                () => document
                    .querySelector('#presentation')
                    .close()
            );

        document.querySelector('#presentationBody')
            .addEventListener('click', event => {
                const chartExport = event.target.closest('[data-presentation-chart]');
                if (chartExport) {
                    exportPresentationChart(
                        chartExport.dataset.presentationChart,
                        chartExport.dataset.presentationChartFormat
                    );
                    return;
                }
                const dataExport = event.target.closest('[data-presentation-export]');
                if (!dataExport) return;
                const formatName = dataExport.dataset.presentationExport;
                if (formatName === 'json') downloadPresentationJson();
                else if (formatName === 'daily-csv') {
                    exportCsv('presentation-daily-first-seen', presentationDailyRows());
                } else if (formatName === 'priority-csv') {
                    exportCsv('presentation-priorities', priorityRows());
                } else if (formatName === 'txt') downloadPresentationText();
            });

        renderStats();
        applyFilters();

        window.addEventListener('load', () => {
            peopleById.clear();
            report.people.forEach(person =>
                peopleById.set(person.id, person));
            rebuildDisplayedPeople();
        }, {once: true});
